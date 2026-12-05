#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

static volatile sig_atomic_t g_stop = 0;
static int g_fd = -1;
static int g_grabbed = 0;
static int g_uinput_fd = -1;

static void on_sig(int sig) {
    (void)sig;
    g_stop = 1;
}

static int test_bit(const unsigned char *bits, int bit) {
    return (bits[bit / 8] >> (bit % 8)) & 1;
}

static int is_gamepad_fd(int fd, int *has_keys_out, int *has_abs_out) {
    char name[256] = {0};
    if (ioctl(fd, EVIOCGNAME(sizeof(name)), name) >= 0) {
        if (strncmp(name, "TOE3K", 5) == 0) return 0; // never grab our own virtual uinput pad
    }

    unsigned char prop[8] = {0};
    unsigned char evbits[(EV_MAX + 7) / 8 + 1] = {0};
    unsigned char keybits[(KEY_MAX + 7) / 8 + 1] = {0};
    unsigned char absbits[(ABS_MAX + 7) / 8 + 1] = {0};

    if (ioctl(fd, EVIOCGPROP(sizeof(prop)), prop) >= 0) {
        if (test_bit(prop, INPUT_PROP_DIRECT)) return 0; // skip touchscreens
    }
    if (ioctl(fd, EVIOCGBIT(0, sizeof(evbits)), evbits) < 0) return 0;

    int has_key = test_bit(evbits, EV_KEY);
    int has_abs = test_bit(evbits, EV_ABS);
    int has_gamepad_key = 0;
    int has_abs_xy = 0;

    if (has_key && ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(keybits)), keybits) >= 0) {
        for (int k = BTN_GAMEPAD; k <= BTN_THUMBR; k++) {
            if (test_bit(keybits, k)) {
                has_gamepad_key = 1;
                break;
            }
        }
    }
    if (has_abs && ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(absbits)), absbits) >= 0) {
        if (test_bit(absbits, ABS_MT_POSITION_X)) return 0; // skip multitouch
        if (test_bit(absbits, ABS_X) && test_bit(absbits, ABS_Y)) has_abs_xy = 1;
    }

    if (has_keys_out) *has_keys_out = has_gamepad_key;
    if (has_abs_out) *has_abs_out = has_abs_xy;
    return has_gamepad_key || (has_key && has_abs_xy);
}

static int find_gamepad(char *out_path, size_t out_len, char *out_name, size_t name_len) {
    DIR *dir = opendir("/dev/input");
    if (!dir) return -1;

    int best_score = 0;
    char best_path[300] = {0};
    char best_name[256] = {0};
    struct dirent *de;

    while ((de = readdir(dir)) != NULL) {
        if (strncmp(de->d_name, "event", 5) != 0) continue;
        char path[300];
        snprintf(path, sizeof(path), "/dev/input/%s", de->d_name);
        int fd = open(path, O_RDONLY | O_NONBLOCK);
        if (fd < 0) continue;

        int hk = 0, ha = 0;
        if (is_gamepad_fd(fd, &hk, &ha)) {
            int score = (hk ? 2 : 0) + (ha ? 1 : 0);
            if (score > best_score) {
                best_score = score;
                snprintf(best_path, sizeof(best_path), "%s", path);
                if (ioctl(fd, EVIOCGNAME(sizeof(best_name)), best_name) < 0) {
                    snprintf(best_name, sizeof(best_name), "Gamepad");
                }
            }
        }
        close(fd);
    }
    closedir(dir);

    if (best_score == 0) return -1;
    snprintf(out_path, out_len, "%s", best_path);
    snprintf(out_name, name_len, "%s", best_name);
    return 0;
}

static int setup_uinput_steer(int src_fd) {
    int ufd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (ufd < 0) return -1;

    struct input_absinfo ax = {0}, ay = {0};
    if (ioctl(src_fd, EVIOCGABS(ABS_X), &ax) < 0) {
        ax.minimum = 0;
        ax.maximum = 255;
        ax.flat = 15;
    }
    if (ioctl(src_fd, EVIOCGABS(ABS_Y), &ay) < 0) {
        ay.minimum = 0;
        ay.maximum = 255;
        ay.flat = 15;
    }

    if (ioctl(ufd, UI_SET_EVBIT, EV_SYN) < 0 ||
        ioctl(ufd, UI_SET_EVBIT, EV_KEY) < 0 ||
        ioctl(ufd, UI_SET_KEYBIT, BTN_SOUTH) < 0 ||
        ioctl(ufd, UI_SET_EVBIT, EV_ABS) < 0 ||
        ioctl(ufd, UI_SET_ABSBIT, ABS_X) < 0 ||
        ioctl(ufd, UI_SET_ABSBIT, ABS_Y) < 0) {
        close(ufd);
        return -1;
    }

    struct uinput_user_dev uidev;
    memset(&uidev, 0, sizeof(uidev));
    snprintf(uidev.name, UINPUT_MAX_NAME_SIZE, "TOE3K Virtual SteerPad");
    uidev.id.bustype = BUS_BLUETOOTH;
    uidev.id.vendor = 0x18d1;
    uidev.id.product = 0x4ee7;
    uidev.id.version = 1;

    uidev.absmin[ABS_X] = ax.minimum;
    uidev.absmax[ABS_X] = ax.maximum;
    uidev.absfuzz[ABS_X] = ax.fuzz;
    uidev.absflat[ABS_X] = ax.flat;

    uidev.absmin[ABS_Y] = ay.minimum;
    uidev.absmax[ABS_Y] = ay.maximum;
    uidev.absfuzz[ABS_Y] = ay.fuzz;
    uidev.absflat[ABS_Y] = ay.flat;

    if (write(ufd, &uidev, sizeof(uidev)) != (ssize_t)sizeof(uidev)) {
        close(ufd);
        return -1;
    }
    if (ioctl(ufd, UI_DEV_CREATE) < 0) {
        close(ufd);
        return -1;
    }
    return ufd;
}

static void emit_uinput_event(int ufd, unsigned short type, unsigned short code, int value) {
    if (ufd < 0) return;
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    ssize_t unused = write(ufd, &ev, sizeof(ev));
    (void)unused;
}

static void release_grab(void) {
    if (g_uinput_fd >= 0) {
        ioctl(g_uinput_fd, UI_DEV_DESTROY);
        close(g_uinput_fd);
        g_uinput_fd = -1;
    }
    if (g_fd >= 0) {
        if (g_grabbed) {
            ioctl(g_fd, EVIOCGRAB, 0);
            g_grabbed = 0;
        }
        close(g_fd);
        g_fd = -1;
    }
}

int main(int argc, char **argv) {
    int want_grab = 1;
    int want_uinput = 0;
    int probe_only = 0;
    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--nograb") == 0) want_grab = 0;
        else if (strcmp(argv[i], "--grab") == 0) want_grab = 1;
        else if (strcmp(argv[i], "--uinput") == 0) want_uinput = 1;
        else if (strcmp(argv[i], "--probe") == 0) probe_only = 1;
    }

    signal(SIGINT, on_sig);
    signal(SIGTERM, on_sig);
    signal(SIGHUP, on_sig);
    signal(SIGPIPE, on_sig);

    char path[300] = {0};
    char name[256] = {0};
    if (find_gamepad(path, sizeof(path), name, sizeof(name)) < 0) {
        printf("NO_DEVICE\n");
        fflush(stdout);
        return 2;
    }

    int fd = open(path, O_RDONLY | O_NONBLOCK);
    if (fd < 0) {
        printf("OPEN_ERR %d\n", errno);
        fflush(stdout);
        return 3;
    }
    g_fd = fd;

    printf("DEV %s %s\n", path, name);
    unsigned char absbits[(ABS_MAX + 7) / 8 + 1] = {0};
    if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(absbits)), absbits) >= 0) {
        for (int c = 0; c <= ABS_MAX; c++) {
            if (test_bit(absbits, c)) {
                struct input_absinfo ai;
                if (ioctl(fd, EVIOCGABS(c), &ai) >= 0) {
                    printf("R %d %d %d\n", c, ai.minimum, ai.maximum);
                }
            }
        }
    }
    fflush(stdout);

    if (probe_only) {
        release_grab();
        return 0;
    }

    if (want_grab) {
        if (ioctl(fd, EVIOCGRAB, 1) == 0) {
            g_grabbed = 1;
            printf("GRABBED 1\n");
        } else {
            printf("GRABBED 0 %d\n", errno);
        }
    } else {
        printf("GRABBED 0\n");
    }

    if (want_uinput) {
        g_uinput_fd = setup_uinput_steer(fd);
        if (g_uinput_fd >= 0) {
            printf("UINPUT 1\n");
        } else {
            printf("UINPUT 0 %d\n", errno);
        }
    } else {
        printf("UINPUT 0\n");
    }
    fflush(stdout);

    struct pollfd pfds[2];
    pfds[0].fd = fd;
    pfds[0].events = POLLIN;
    pfds[1].fd = STDIN_FILENO;
    pfds[1].events = POLLIN | POLLHUP | POLLERR;

    struct input_event ev;
    int uinput_dirty = 0;
    while (!g_stop) {
        int pr = poll(pfds, 2, 1000);
        if (pr < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (pfds[1].revents & (POLLHUP | POLLERR)) {
            break;
        }
        if (pfds[1].revents & POLLIN) {
            char buf[64];
            ssize_t nr = read(STDIN_FILENO, buf, sizeof(buf));
            if (nr <= 0) break;
        }
        if (pfds[0].revents & (POLLERR | POLLHUP)) {
            break;
        }
        if (pfds[0].revents & POLLIN) {
            ssize_t r;
            int need_flush = 0;
            while ((r = read(fd, &ev, sizeof(ev))) == (ssize_t)sizeof(ev)) {
                if (ev.type == EV_KEY) {
                    printf("K %u %d\n", ev.code, ev.value);
                    need_flush = 1;
                } else if (ev.type == EV_ABS) {
                    printf("A %u %d\n", ev.code, ev.value);
                    if (g_uinput_fd >= 0 && ev.code == ABS_X) {
                        emit_uinput_event(g_uinput_fd, EV_ABS, ABS_X, ev.value);
                        uinput_dirty = 1;
                    }
                } else if (ev.type == EV_SYN && ev.code == SYN_REPORT) {
                    printf("S\n");
                    need_flush = 1;
                    if (g_uinput_fd >= 0 && uinput_dirty) {
                        emit_uinput_event(g_uinput_fd, EV_SYN, SYN_REPORT, 0);
                        uinput_dirty = 0;
                    }
                }
            }
            if (need_flush) fflush(stdout);
            if (r < 0 && errno != EAGAIN && errno != EINTR) break;
        }
    }

    release_grab();
    return 0;
}
