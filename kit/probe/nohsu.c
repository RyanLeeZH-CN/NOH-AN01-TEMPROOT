/*
 * nohsu.c — NOH-AN01 temporary root client, Magisk-like su front-end.
 *
 * Modes:
 *   su -c "cmd"            run one command (line protocol), exit code = cmd's exit code
 *   su 0 sh -c "..."       KernelSU/Magisk style (leading uid arg), argv-preserving via shell quoting
 *   su                     interactive shell over the root daemon socket (!SHELL mode, stdio relay)
 *   echo "cmd" | su        stdin script (same as interactive shell mode)
 *   su -v | --version      print version
 *   nohsu -c "cmd" ...     (same binary, old name)
 *
 * Protocol: unix stream /data/local/tmp/noh_root.sock
 *   - command line: "<cmd>\n"  -> daemon runs /system/bin/sh -c <cmd>, appends "\n__RC=<n>__\n"
 *   - shell mode  : "!SHELL\n" -> daemon runs /system/bin/sh with socket as stdin/stdout/stderr
 */
#define _GNU_SOURCE
#include <errno.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#define ROOT_SOCK_PATH "/data/local/tmp/noh_root.sock"
#define VERSION_STR "NOH-Magisk 1.0 (temporary root: GhostLock + SELinux permissive)"

static int connect_daemon(void) {
  int s = socket(AF_UNIX, SOCK_STREAM, 0);
  if (s < 0) { fprintf(stderr, "su: socket: %s\n", strerror(errno)); return -1; }
  struct sockaddr_un sa;
  memset(&sa, 0, sizeof(sa));
  sa.sun_family = AF_UNIX;
  snprintf(sa.sun_path, sizeof(sa.sun_path), "%s", ROOT_SOCK_PATH);
  if (connect(s, (struct sockaddr *)&sa, sizeof(sa)) != 0) {
    fprintf(stderr, "su: cannot connect %s (%s)\n"
                    "    root daemon 未运行：请先打开 NOH Root App 完成一键 Root\n",
            ROOT_SOCK_PATH, strerror(errno));
    close(s);
    return -1;
  }
  return s;
}

static int run_line(const char *cmd, size_t len) {
  int s = connect_daemon();
  if (s < 0) return 126;
  {
    const char *p = cmd;
    size_t left = len;
    while (left > 0) {
      ssize_t w = write(s, p, left);
      if (w <= 0) break;
      p += w; left -= (size_t)w;
    }
    ssize_t w2 = write(s, "\n", 1); (void)w2;
  }
  shutdown(s, SHUT_WR);
  size_t cap = 65536, outlen = 0;
  char *buf = malloc(cap);
  if (!buf) { close(s); return 126; }
  for (;;) {
    if (outlen + 4096 > cap) {
      if (cap > (16u << 20)) break;
      cap *= 2;
      char *nb = realloc(buf, cap);
      if (!nb) break;
      buf = nb;
    }
    ssize_t r = read(s, buf + outlen, cap - outlen - 1);
    if (r <= 0) break;
    outlen += (size_t)r;
  }
  close(s);
  buf[outlen] = 0;
  int rc = 0;
  char *mark = NULL;
  for (size_t i = 0; i + 5 <= outlen; i++)
    if (memcmp(buf + i, "__RC=", 5) == 0) mark = buf + i;
  if (mark) {
    rc = atoi(mark + 5);
    char *cut = mark;
    if (cut > buf && cut[-1] == '\n') cut--;
    outlen = (size_t)(cut - buf);
    buf[outlen] = 0;
  }
  if (outlen > 0) {
    fwrite(buf, 1, outlen, stdout);
    if (buf[outlen - 1] != '\n') fputc('\n', stdout);
    fflush(stdout);
  }
  free(buf);
  return rc;
}

static int run_shell(void) {
  int s = connect_daemon();
  if (s < 0) return 126;
  const char *hello = "!SHELL\n";
  if (write(s, hello, strlen(hello)) < 0) { close(s); return 126; }
  struct pollfd pf[2];
  pf[0].fd = 0; pf[0].events = POLLIN;
  pf[1].fd = s; pf[1].events = POLLIN;
  int stdin_open = 1;
  char buf[8192];
  for (;;) {
    pf[0].fd = stdin_open ? 0 : -1;
    int pr = poll(pf, 2, -1);
    if (pr < 0) { if (errno == EINTR) continue; break; }
    if (pf[1].revents & (POLLIN | POLLHUP | POLLERR)) {
      ssize_t n = read(s, buf, sizeof(buf));
      if (n <= 0) break;
      ssize_t off = 0;
      while (off < n) {
        ssize_t w = write(1, buf + off, (size_t)(n - off));
        if (w <= 0) break;
        off += w;
      }
    }
    if (stdin_open && (pf[0].revents & (POLLIN | POLLHUP | POLLERR))) {
      ssize_t n = read(0, buf, sizeof(buf));
      if (n <= 0) {
        stdin_open = 0;
        shutdown(s, SHUT_WR);
      } else {
        ssize_t off = 0;
        while (off < n) {
          ssize_t w = write(s, buf + off, (size_t)(n - off));
          if (w <= 0) break;
          off += w;
        }
      }
    }
  }
  close(s);
  return 0;
}

/* shell-quote one argv element */
static size_t append_quoted(char *out, size_t cap, size_t n, const char *arg) {
  if (n + 1 < cap) out[n++] = '\'';
  for (const char *p = arg; *p && n + 1 < cap; p++) {
    if (*p == '\'') {
      if (n + 4 < cap) { memcpy(out + n, "'\\''", 4); n += 4; }
    } else {
      out[n++] = *p;
    }
  }
  if (n + 1 < cap) out[n++] = '\'';
  return n;
}

int main(int argc, char **argv) {
  char cmd[8192];
  size_t n = 0;
  memset(cmd, 0, sizeof(cmd));

  if (argc >= 2 && (strcmp(argv[1], "-v") == 0 || strcmp(argv[1], "-V") == 0 ||
                    strcmp(argv[1], "--version") == 0)) {
    printf("%s\n", VERSION_STR);
    return 0;
  }
  if (argc >= 2 && (strcmp(argv[1], "-h") == 0 || strcmp(argv[1], "--help") == 0)) {
    printf("usage: su [-c CMD | 0 ARGV... | ARGV...]   (NOH temporary root)\n");
    return 0;
  }
  if (argc >= 3 && strcmp(argv[1], "-c") == 0) {
    n = (size_t)snprintf(cmd, sizeof(cmd), "%s", argv[2]);
  } else if (argc >= 3 && strcmp(argv[1], "0") == 0) {
    /* KernelSU style: su 0 <argv...> -> preserve argv via shell quoting */
    for (int i = 2; i < argc && n + 8 < sizeof(cmd); i++) {
      if (i > 2) cmd[n++] = ' ';
      n = append_quoted(cmd, sizeof(cmd), n, argv[i]);
    }
  } else if (argc >= 2) {
    /* su <cmd...> */
    for (int i = 1; i < argc && n + 8 < sizeof(cmd); i++) {
      if (i > 1) cmd[n++] = ' ';
      n = append_quoted(cmd, sizeof(cmd), n, argv[i]);
    }
  } else {
    return run_shell();
  }
  if (n >= sizeof(cmd)) n = sizeof(cmd) - 1;
  cmd[n] = 0;
  while (n > 0 && (cmd[n - 1] == '\n' || cmd[n - 1] == '\r')) cmd[--n] = 0;
  if (n == 0) return 0;
  return run_line(cmd, n);
}
