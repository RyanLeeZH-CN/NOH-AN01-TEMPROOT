#define _GNU_SOURCE
#include <sched.h>
#include <stdio.h>
#include <errno.h>
#include <string.h>
#include <unistd.h>
int main(int argc,char**argv){
  if(argc<2){printf("usage: unshare_exec prog args...\n");return 2;}
  if(unshare(CLONE_NEWNS)!=0){printf("unshare err=%s\n",strerror(errno));return 3;}
  char lk[128]={0}; ssize_t n=readlink("/proc/self/ns/mnt",lk,sizeof(lk)-1); if(n>0){lk[n]=0;printf("child ns=%s\n",lk);}
  execv(argv[1],&argv[1]);
  printf("execv err=%s\n",strerror(errno)); return 4;
}
