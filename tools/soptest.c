#define _GNU_SOURCE
#include <stdio.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/ioctl.h>
#include <errno.h>
#include <string.h>
#include <stdint.h>

int main(void) {
  unsigned char buf[0x120];
  memset(buf, 0, sizeof(buf));
  *(uint32_t *)(buf + 0x108) = 0x1ff; /* pass copy, then fail validation early */
  int fd = open("/dev/sop_unprivileged", O_RDONLY | O_CLOEXEC);
  printf("open O_RDONLY fd=%d errno=%d\n", fd, errno);
  if (fd >= 0) {
    errno = 0;
    int r = ioctl(fd, 0x4120ff03UL, buf);
    printf("ioctl 0x4120ff03 ret=%d errno=%d\n", r, errno);
    errno = 0;
    r = ioctl(fd, 0xc120ff02UL, buf);
    printf("ioctl 0xc120ff02 ret=%d errno=%d\n", r, errno);
    close(fd);
  }
  int fd2 = open("/dev/sop_privileged", O_RDONLY | O_CLOEXEC);
  printf("open priv O_RDONLY fd=%d errno=%d\n", fd2, errno);
  if (fd2 >= 0) {
    errno = 0;
    int r = ioctl(fd2, 0x4120ff03UL, buf);
    printf("priv ioctl 0x4120ff03 ret=%d errno=%d\n", r, errno);
    close(fd2);
  }
  return 0;
}
