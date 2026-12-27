#include <stdio.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <string.h>
#include <sys/ioctl.h>
int main(void) {
  int fd = open("/dev/ashmem", O_RDWR | O_CLOEXEC);
  printf("open fd=%d errno=%d (%s)\n", fd, errno, strerror(errno));
  if (fd < 0) return 1;
  char buf[64];
  memset(buf, 0, sizeof(buf));
  errno = 0;
  ssize_t r = pread(fd, buf, 16, 0);
  printf("pread ret=%zd errno=%d (%s)\n", r, errno, strerror(errno));
  errno = 0;
  r = read(fd, buf, 16);
  printf("read ret=%zd errno=%d (%s)\n", r, errno, strerror(errno));
  errno = 0;
  r = pwrite(fd, "abc", 3, 0);
  printf("pwrite ret=%zd errno=%d (%s)\n", r, errno, strerror(errno));
  unsigned long sz = 0;
  errno = 0;
  long ir = ioctl(fd, _IO(0x77, 4), &sz);
  printf("GET_SIZE ret=%ld errno=%d size=%lu\n", ir, errno, sz);
  return 0;
}
