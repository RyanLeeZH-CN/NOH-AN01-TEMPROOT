#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

static FILE *out;
static void dump_file(const char *path, const char *label, int maxlines) {
  int fd = open(path, O_RDONLY);
  fprintf(out, "--- %s (%s) fd=%d errno=%d\n", label, path, fd, fd < 0 ? errno : 0);
  if (fd < 0) return;
  char buf[4096];
  char *all = NULL; size_t len = 0, cap = 0;
  ssize_t n;
  while ((n = read(fd, buf, sizeof(buf))) > 0) {
    if (len + (size_t)n + 1 > cap) { cap = (len + (size_t)n + 1) * 2; all = realloc(all, cap); }
    memcpy(all + len, buf, (size_t)n); len += (size_t)n;
  }
  close(fd);
  if (!all) return;
  all[len] = 0;
  int line = 0;
  char *save = NULL;
  for (char *l = strtok_r(all, "\n", &save); l && line < maxlines; l = strtok_r(NULL, "\n", &save)) {
    if (strstr(l, "/system/bin") || strstr(l, "overlay") || line < 3) { fprintf(out, "%s\n", l); line++; }
    else if (line >= maxlines) break;
  }
  free(all);
}

static pid_t find_pid(const char *comm) {
  DIR *d = opendir("/proc");
  if (!d) return -1;
  struct dirent *de;
  pid_t res = -1;
  while ((de = readdir(d))) {
    int p = atoi(de->d_name);
    if (p <= 0) continue;
    char path[64], b[64] = {0};
    snprintf(path, sizeof(path), "/proc/%d/comm", p);
    int fd = open(path, O_RDONLY);
    if (fd < 0) continue;
    ssize_t n = read(fd, b, sizeof(b) - 1);
    close(fd);
    if (n > 0) { while (n > 0 && (b[n-1] == '\n' || b[n-1] == '\r')) b[--n] = 0; if (strcmp(b, comm) == 0) { res = p; break; } }
  }
  closedir(d);
  return res;
}

static void dump_proc(pid_t pid, const char *name) {
  char p[64], lk[128] = {0};
  ssize_t n;
  snprintf(p, sizeof(p), "/proc/%d/ns/mnt", pid);
  n = readlink(p, lk, sizeof(lk)-1); if (n > 0) { lk[n] = 0; fprintf(out, "[%s pid=%d] mntns=%s\n", name, pid, lk); } else fprintf(out, "[%s pid=%d] mntns readlink errno=%d\n", name, pid, errno);
  snprintf(p, sizeof(p), "/proc/%d/root", pid);
  memset(lk,0,sizeof(lk)); n = readlink(p, lk, sizeof(lk)-1); if (n > 0) { lk[n] = 0; fprintf(out, "[%s] root=%s\n", name, lk); } else fprintf(out, "[%s] root readlink errno=%d\n", name, errno);
  snprintf(p, sizeof(p), "/proc/%d/mountinfo", pid);
  dump_file(p, name, 200);
}

int main(void) {
  out = fopen("/data/local/tmp/dump.txt", "w");
  if (!out) return 1;
  chmod("/data/local/tmp/dump.txt", 0666);
  setvbuf(out, NULL, _IONBF, 0);
  pid_t adbd = find_pid("adbd");
  fprintf(out, "self=%d adbd=%d\n", (int)getpid(), (int)adbd);
  dump_proc(1, "init");
  if (adbd > 0) dump_proc(adbd, "adbd");
  dump_proc(getpid(), "self");
  /* 尝试 exec /system/bin/sh from this process */
  pid_t p = fork();
  if (p == 0) {
    execl("/system/bin/sh", "sh", "-c", "echo DUMP_EXEC_OK > /data/local/tmp/dump_exec.txt", (char*)0);
    int e = errno;
    FILE *f = fopen("/data/local/tmp/dump_exec.txt", "w");
    if (f) { fprintf(f, "EXECL_ERR=%d %s\n", e, strerror(e)); fclose(f); }
    _exit(111);
  }
  int st = 0; waitpid(p, &st, 0);
  fprintf(out, "self exec /system/bin/sh status=%d exit=%d\n", st, WIFEXITED(st) ? WEXITSTATUS(st) : -1);
  fclose(out);
  chmod("/data/local/tmp/dump.txt", 0666);
  return 0;
}
