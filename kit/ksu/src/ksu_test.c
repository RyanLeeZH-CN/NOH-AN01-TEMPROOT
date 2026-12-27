/* ksu_test — 验证 kernelsu_noh 模块 prctl 超调用与 legacy ioctl */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdint.h>
#include <unistd.h>
#include <sys/syscall.h>
#include <sys/ioctl.h>
#include <string.h>
#include <errno.h>

#ifndef __NR_prctl
#define __NR_prctl 167
#endif
#define KSU_PRCTL_OPTION 0xDEADBEEFU
#define KSU_PRCTL_CMD_GRANT_ROOT 0U
#define KSU_PRCTL_CMD_GET_VERSION 2U
#define KSU_PRCTL_CMD_GET_FD 100U
#define KSU_IOCTL_GET_INFO_LEGACY 0x80004b02UL

static long kprctl(unsigned long a1, unsigned long a2, unsigned long a3, unsigned long a4, unsigned long a5) {
  return syscall(__NR_prctl, a1, a2, a3, a4, a5);
}

int main(int argc, char **argv) {
  uint32_t ver = 0, flags = 0, res = 0;
  errno = 0;
  long r = kprctl(KSU_PRCTL_OPTION, KSU_PRCTL_CMD_GET_VERSION,
                  (unsigned long)&ver, (unsigned long)&flags, (unsigned long)&res);
  printf("PRCTL_VER ret=%ld errno=%d reply=0x%x ver=%u flags=0x%x\n", r, errno, res, ver, flags);
  int ok_ver = (res == KSU_PRCTL_OPTION && ver != 0);

  int fd = -1; res = 0; errno = 0;
  r = kprctl(KSU_PRCTL_OPTION, KSU_PRCTL_CMD_GET_FD, (unsigned long)&fd, 0, (unsigned long)&res);
  printf("PRCTL_FD ret=%ld errno=%d reply=0x%x fd=%d\n", r, errno, res, fd);
  int ok_fd = (res == KSU_PRCTL_OPTION && fd >= 0);

  if (ok_fd) {
    uint32_t info[4] = {0};
    errno = 0;
    long ir = ioctl(fd, KSU_IOCTL_GET_INFO_LEGACY, info);
    printf("IOCTL_INFO ret=%ld errno=%d version=%u flags=0x%x features=0x%x uapi=%u\n",
           ir, errno, info[0], info[1], info[2], info[3]);
  }
  printf("UID uid=%d euid=%d\n", (int)getuid(), (int)geteuid());
  if (argc > 1 && strcmp(argv[1], "grant") == 0) {
    res = 0; errno = 0;
    r = kprctl(KSU_PRCTL_OPTION, KSU_PRCTL_CMD_GRANT_ROOT, 0, 0, (unsigned long)&res);
    printf("PRCTL_GRANT ret=%ld errno=%d reply=0x%x uid=%d euid=%d\n",
           r, errno, res, (int)getuid(), (int)geteuid());
  }
  return (ok_ver && ok_fd) ? 0 : 1;
}
