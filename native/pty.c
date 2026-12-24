/*
 * PTY helper for Ubuntu Terminal.
 *
 * Usage: libpty.so COLS ROWS -- COMMAND [ARGS...]
 *
 * The Android app talks to this helper over pipes; the helper owns a real
 * pseudo-terminal and relays bytes both ways, so the child process (shell /
 * proot / Ubuntu bash) sees a proper interactive terminal.
 *
 * Window resize: the app sends  ESC ] 777 ; COLS ; ROWS BEL  on stdin.
 * The helper intercepts that exact sequence and applies TIOCSWINSZ.
 *
 * IMPORTANT: this is built with -nostdlib and raw syscalls only.
 * A statically linked glibc binary dies instantly on Android with SIGSYS
 * (exit code 159) because glibc startup calls syscalls Android's seccomp
 * filter traps (set_robust_list, rseq, ...). No libc = no such calls.
 */

typedef long i64;
typedef unsigned long u64;
typedef unsigned int u32;
typedef unsigned short u16;

#define NULL ((void *)0)

/* ---- syscall numbers ---- */
#if defined(__aarch64__)
# define SYS_read 63
# define SYS_write 64
# define SYS_openat 56
# define SYS_close 57
# define SYS_ppoll 73
# define SYS_ioctl 29
# define SYS_dup3 24
# define SYS_setsid 157
# define SYS_clone 220
# define SYS_execve 221
# define SYS_exit_group 94
# define SYS_wait4 260
# define SYS_kill 129
#elif defined(__arm__)
# define SYS_read 3
# define SYS_write 4
# define SYS_openat 322
# define SYS_close 6
# define SYS_ppoll 336
# define SYS_ioctl 54
# define SYS_dup3 330
# define SYS_setsid 66
# define SYS_fork 2
# define SYS_execve 11
# define SYS_exit_group 248
# define SYS_wait4 114
# define SYS_kill 37
#elif defined(__x86_64__)
# define SYS_read 0
# define SYS_write 1
# define SYS_openat 257
# define SYS_close 3
# define SYS_ppoll 271
# define SYS_ioctl 16
# define SYS_dup3 292
# define SYS_setsid 112
# define SYS_fork 57
# define SYS_execve 59
# define SYS_exit_group 231
# define SYS_wait4 61
# define SYS_kill 62
#else
# error "unsupported architecture"
#endif

static i64 sys6(i64 nr, i64 a, i64 b, i64 c, i64 d, i64 e, i64 f) {
    i64 ret;
#if defined(__aarch64__)
    register i64 x8 __asm__("x8") = nr;
    register i64 x0 __asm__("x0") = a;
    register i64 x1 __asm__("x1") = b;
    register i64 x2 __asm__("x2") = c;
    register i64 x3 __asm__("x3") = d;
    register i64 x4 __asm__("x4") = e;
    register i64 x5 __asm__("x5") = f;
    __asm__ volatile("svc 0" : "=r"(x0)
                     : "r"(x8), "r"(x0), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5)
                     : "memory");
    ret = x0;
#elif defined(__arm__)
    register i64 r7 __asm__("r7") = nr;
    register i64 r0 __asm__("r0") = a;
    register i64 r1 __asm__("r1") = b;
    register i64 r2 __asm__("r2") = c;
    register i64 r3 __asm__("r3") = d;
    register i64 r4 __asm__("r4") = e;
    register i64 r5 __asm__("r5") = f;
    __asm__ volatile("svc 0" : "=r"(r0)
                     : "r"(r7), "r"(r0), "r"(r1), "r"(r2), "r"(r3), "r"(r4), "r"(r5)
                     : "memory");
    ret = r0;
#elif defined(__x86_64__)
    register i64 r10 __asm__("r10") = d;
    register i64 r8 __asm__("r8") = e;
    register i64 r9 __asm__("r9") = f;
    __asm__ volatile("syscall" : "=a"(ret)
                     : "a"(nr), "D"(a), "S"(b), "d"(c), "r"(r10), "r"(r8), "r"(r9)
                     : "rcx", "r11", "memory");
#endif
    return ret;
}

#define sys1(nr, a) sys6(nr, (i64)(a), 0, 0, 0, 0, 0)
#define sys2(nr, a, b) sys6(nr, (i64)(a), (i64)(b), 0, 0, 0, 0)
#define sys3(nr, a, b, c) sys6(nr, (i64)(a), (i64)(b), (i64)(c), 0, 0, 0)
#define sys5(nr, a, b, c, d, e) sys6(nr, (i64)(a), (i64)(b), (i64)(c), (i64)(d), (i64)(e), 0)

/* ---- tiny libc replacements (compiler may also emit calls to these) ---- */
void *memcpy(void *dst, const void *src, u64 n) {
    char *d = dst; const char *s = src;
    for (u64 i = 0; i < n; i++) d[i] = s[i];
    return dst;
}
void *memset(void *dst, int v, u64 n) {
    char *d = dst;
    for (u64 i = 0; i < n; i++) d[i] = (char)v;
    return dst;
}
u64 strlen(const char *s) { u64 n = 0; while (s[n]) n++; return n; }
void *memmove(void *dst, const void *src, u64 n) {
    char *d = dst; const char *s = src;
    if (d < s) { for (u64 i = 0; i < n; i++) d[i] = s[i]; }
    else { for (u64 i = n; i > 0; i--) d[i - 1] = s[i - 1]; }
    return dst;
}
static u64 my_strlen(const char *s) { return strlen(s); }
static int my_strcmp(const char *a, const char *b) {
    while (*a && *a == *b) { a++; b++; }
    return (unsigned char)*a - (unsigned char)*b;
}
static int my_atoi(const char *s) {
    int v = 0, sign = 1;
    if (*s == '-') { sign = -1; s++; }
    while (*s >= '0' && *s <= '9') { v = v * 10 + (*s - '0'); s++; }
    return v * sign;
}
static void write_all(int fd, const char *buf, u64 n) {
    while (n > 0) {
        i64 w = sys3(SYS_write, fd, buf, n);
        if (w <= 0) return;
        buf += w; n -= (u64)w;
    }
}
static void write_str(int fd, const char *s) { write_all(fd, s, my_strlen(s)); }
static void write_int(int fd, i64 v) {
    char buf[24]; int i = 0;
    if (v == 0) { write_str(fd, "0"); return; }
    if (v < 0) { write_str(fd, "-"); v = -v; }
    while (v > 0) { buf[i++] = (char)('0' + v % 10); v /= 10; }
    while (i > 0) { char c = buf[--i]; write_all(fd, &c, 1); }
}
static void die(const char *what, i64 err) {
    write_str(2, "pty: ");
    write_str(2, what);
    write_str(2, " failed, errno=");
    write_int(2, -err);
    write_str(2, "\n");
    sys1(SYS_exit_group, 1);
    __builtin_unreachable();
}

/* ---- terminal plumbing ---- */
#define AT_FDCWD (-100)
#define O_RDWR 2
#define O_NOCTTY 0400
#define TIOCGWINSZ 0x5413
#define TIOCSWINSZ 0x5414
#define TIOCSCTTY 0x540E
#define TIOCGPTN 0x80045430
#define TIOCSPTLCK 0x40045431
#define POLLIN 1
#define POLLERR 8
#define POLLHUP 16
#define WNOHANG 1
#define SIGHUP 1
#define SIGCHLD 17

struct winsize { u16 ws_row, ws_col, ws_xpixel, ws_ypixel; };
struct pollfd { int fd; short events; short revents; };
struct timespec { i64 tv_sec; i64 tv_nsec; };

static int master_fd = -1;
static i64 child_pid = -1;

static void set_winsize(int cols, int rows) {
    if (master_fd < 0 || cols <= 0 || rows <= 0) return;
    struct winsize ws;
    ws.ws_row = (u16)rows; ws.ws_col = (u16)cols;
    ws.ws_xpixel = 0; ws.ws_ypixel = 0;
    sys3(SYS_ioctl, master_fd, TIOCSWINSZ, &ws);
}

/* Resize-sequence parser: ESC ] 777 ; cols ; rows BEL */
static const char RESIZE_PREFIX[] = "\x1b]777;";
static int parse_state = 0;
static int prefix_matched = 0;
static char num_buf[32];
static int num_len = 0;

static void forward_byte(char c) { sys3(SYS_write, master_fd, &c, 1); }

static void handle_input_byte(char c) {
    if (parse_state == 0) {
        if (c == RESIZE_PREFIX[0]) { parse_state = 1; prefix_matched = 1; }
        else forward_byte(c);
        return;
    }
    if (parse_state == 1) {
        if (c == RESIZE_PREFIX[prefix_matched]) {
            prefix_matched++;
            if (RESIZE_PREFIX[prefix_matched] == '\0') { parse_state = 2; num_len = 0; }
        } else {
            for (int i = 0; i < prefix_matched; i++) forward_byte(RESIZE_PREFIX[i]);
            parse_state = 0; prefix_matched = 0;
            handle_input_byte(c);
        }
        return;
    }
    if (c == '\a') {
        num_buf[num_len] = '\0';
        int cols = my_atoi(num_buf);
        const char *semi = num_buf;
        while (*semi && *semi != ';') semi++;
        int rows = (*semi == ';') ? my_atoi(semi + 1) : 0;
        if (cols > 0 && rows > 0) set_winsize(cols, rows);
        parse_state = 0; num_len = 0;
    } else if (num_len < 31 && ((c >= '0' && c <= '9') || c == ';')) {
        num_buf[num_len++] = c;
    } else {
        for (int i = 0; RESIZE_PREFIX[i]; i++) forward_byte(RESIZE_PREFIX[i]);
        for (int i = 0; i < num_len; i++) forward_byte(num_buf[i]);
        parse_state = 0; num_len = 0;
        handle_input_byte(c);
    }
}

static i64 do_fork(void) {
#if defined(__aarch64__)
    /* clone(SIGCHLD, NULL, NULL, NULL, NULL) == fork() */
    return sys5(SYS_clone, SIGCHLD, 0, 0, 0, 0);
#else
    return sys1(SYS_fork, 0);
#endif
}

static int exit_status_of(int status) {
    if ((status & 0x7f) == 0) return (status >> 8) & 0xff;   /* exited */
    return 128 + (status & 0x7f);                              /* signaled */
}

int main_entry(long *sp) {
    int argc = (int)sp[0];
    char **argv = (char **)(sp + 1);
    char **envp = argv + argc + 1;

    if (argc < 5 || my_strcmp(argv[3], "--") != 0) {
        write_str(2, "usage: libpty.so COLS ROWS -- COMMAND [ARGS...]\n");
        return 2;
    }
    int cols = my_atoi(argv[1]);
    int rows = my_atoi(argv[2]);
    if (cols <= 0) cols = 80;
    if (rows <= 0) rows = 24;

    i64 fd = sys3(SYS_openat, AT_FDCWD, "/dev/ptmx", O_RDWR | O_NOCTTY);
    if (fd < 0) die("open /dev/ptmx", fd);
    master_fd = (int)fd;

    int unlock = 0;
    i64 r = sys3(SYS_ioctl, master_fd, TIOCSPTLCK, &unlock);
    if (r < 0) die("TIOCSPTLCK", r);
    unsigned int pty_num = 0;
    r = sys3(SYS_ioctl, master_fd, TIOCGPTN, &pty_num);
    if (r < 0) die("TIOCGPTN", r);

    /* slave path: /dev/pts/<num> */
    char slave_name[32];
    const char *prefix = "/dev/pts/";
    int pos = 0;
    while (prefix[pos]) { slave_name[pos] = prefix[pos]; pos++; }
    char digits[12]; int di = 0;
    unsigned int n = pty_num;
    if (n == 0) digits[di++] = '0';
    while (n > 0) { digits[di++] = (char)('0' + n % 10); n /= 10; }
    while (di > 0) slave_name[pos++] = digits[--di];
    slave_name[pos] = '\0';

    set_winsize(cols, rows);

    child_pid = do_fork();
    if (child_pid < 0) die("fork", child_pid);

    if (child_pid == 0) {
        /* Child: new session, controlling tty = pty slave. */
        sys1(SYS_close, master_fd);
        sys1(SYS_setsid, 0);
        i64 slave = sys3(SYS_openat, AT_FDCWD, slave_name, O_RDWR);
        if (slave < 0) die("open pty slave", slave);
        sys3(SYS_ioctl, slave, TIOCSCTTY, 0);
        if (slave != 0) sys3(SYS_dup3, slave, 0, 0);
        if (slave != 1) sys3(SYS_dup3, slave, 1, 0);
        if (slave != 2) sys3(SYS_dup3, slave, 2, 0);
        if (slave > 2) sys1(SYS_close, slave);

        char **cmd = &argv[4];
        r = sys3(SYS_execve, cmd[0], cmd, envp);
        /* No slash in name: try /system/bin/<cmd> */
        int has_slash = 0;
        for (const char *p = cmd[0]; *p; p++) if (*p == '/') has_slash = 1;
        if (!has_slash) {
            char path[256];
            const char *dir = "/system/bin/";
            int i = 0;
            while (dir[i] && i < 200) { path[i] = dir[i]; i++; }
            const char *p = cmd[0];
            while (*p && i < 250) path[i++] = *p++;
            path[i] = '\0';
            r = sys3(SYS_execve, path, cmd, envp);
        }
        write_str(2, "pty: exec ");
        write_str(2, cmd[0]);
        write_str(2, " failed, errno=");
        write_int(2, -r);
        write_str(2, "\n");
        sys1(SYS_exit_group, 127);
        __builtin_unreachable();
    }

    /* Parent: relay stdin -> master, master -> stdout. */
    int stdin_open = 1;
    char buf[8192];
    for (;;) {
        struct pollfd fds[2];
        fds[0].fd = stdin_open ? 0 : -1;
        fds[0].events = POLLIN; fds[0].revents = 0;
        fds[1].fd = master_fd;
        fds[1].events = POLLIN; fds[1].revents = 0;
        struct timespec timeout;
        timeout.tv_sec = 0; timeout.tv_nsec = 200000000;
        i64 ready = sys5(SYS_ppoll, fds, 2, &timeout, 0, 0);
        if (ready < 0) {
            if (ready == -4) continue; /* EINTR */
            break;
        }

        if (stdin_open && (fds[0].revents & (POLLIN | POLLHUP | POLLERR))) {
            i64 rd = sys3(SYS_read, 0, buf, sizeof(buf));
            if (rd > 0) {
                for (i64 i = 0; i < rd; i++) handle_input_byte(buf[i]);
            } else {
                stdin_open = 0;
                sys2(SYS_kill, child_pid, SIGHUP);
            }
        }

        if (fds[1].revents & (POLLIN | POLLHUP | POLLERR)) {
            i64 rd = sys3(SYS_read, master_fd, buf, sizeof(buf));
            if (rd > 0) {
                write_all(1, buf, (u64)rd);
            } else {
                break;
            }
        }

        int status = 0;
        i64 done = sys6(SYS_wait4, child_pid, (i64)&status, WNOHANG, 0, 0, 0);
        if (done == child_pid) {
            /* Drain remaining output, then exit with child's status. */
            for (;;) {
                struct pollfd p;
                p.fd = master_fd; p.events = POLLIN; p.revents = 0;
                struct timespec t;
                t.tv_sec = 0; t.tv_nsec = 100000000;
                if (sys5(SYS_ppoll, &p, 1, &t, 0, 0) <= 0) break;
                i64 rd = sys3(SYS_read, master_fd, buf, sizeof(buf));
                if (rd <= 0) break;
                write_all(1, buf, (u64)rd);
            }
            return exit_status_of(status);
        }
    }

    int status = 0;
    sys6(SYS_wait4, child_pid, (i64)&status, 0, 0, 0, 0);
    return exit_status_of(status);
}

#if defined(__aarch64__)
__attribute__((naked)) void _start(void) {
    __asm__ volatile(
        "mov x0, sp\n"
        "bl main_entry\n"
        "mov x8, 94\n"
        "svc 0\n");
}
#elif defined(__arm__)
__attribute__((naked)) void _start(void) {
    __asm__ volatile(
        "mov r0, sp\n"
        "bl main_entry\n"
        "mov r7, #248\n"
        "svc 0\n");
}
#elif defined(__x86_64__)
__attribute__((naked)) void _start(void) {
    __asm__ volatile(
        "mov %rsp, %rdi\n"
        "call main_entry\n"
        "mov %rax, %rdi\n"
        "mov $231, %rax\n"
        "syscall\n");
}
#endif
