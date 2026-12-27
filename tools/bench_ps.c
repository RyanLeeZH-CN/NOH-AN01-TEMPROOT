#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/eventfd.h>
#include <sys/resource.h>
#include <sys/select.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#define NFDS 320
#define WORDS 5
static uint64_t in_t[WORDS], out_t[WORDS], ex_t[WORDS];
static uint64_t in_c[WORDS], out_c[WORDS], ex_c[WORDS];

static void mk_templates(uint64_t fake_fops, uint64_t target, uint64_t fake_lock, uint64_t fake_task) {
  memset(in_t,0,sizeof in_t); memset(out_t,0,sizeof out_t); memset(ex_t,0,sizeof ex_t);
  out_t[3]=fake_fops;
  ex_t[0]=target;
  ex_t[4]=fake_task;
  in_t[0]=fake_lock;
  in_t[1]=0x01010182ULL;
}
static uint64_t rdns(void){ uint64_t v; __asm__ __volatile__("mrs %0, cntvct_el0":"=r"(v)); return v; }

int main(int argc, char **argv) {
  int mode = argc>1 ? atoi(argv[1]) : 2; // 0 none, 1 fast dummies, 2 epoll dummies
  int secs = argc>2 ? atoi(argv[2]) : 2;
  struct rlimit rl; getrlimit(RLIMIT_NOFILE,&rl); rl.rlim_cur=rl.rlim_max; setrlimit(RLIMIT_NOFILE,&rl);
  uint64_t fake_fops=0xffffffc327570180ULL, target=0xffffff8d0c2e5978ULL,
           fake_lock=0xffffffc3275704d0ULL, fake_task=0xffffffc327572380ULL;
  mk_templates(fake_fops,target,fake_lock,fake_task);
  if (mode>=1) { in_t[3]=~0ULL; in_t[4]=~0ULL; out_t[2]=~0ULL; }
  // move stdio high to avoid clobber
  int flags=fcntl(0,F_GETFL); (void)flags;
  int devnull=open("/dev/null",O_RDONLY);
  int efd=eventfd(0,EFD_CLOEXEC|EFD_NONBLOCK);
  uint64_t one=1; if(write(efd,&one,8)!=8){perror("eventfd write");return 1;}
  int epfd=epoll_create1(EPOLL_CLOEXEC);
  struct epoll_event ev; memset(&ev,0,sizeof ev); ev.events=EPOLLIN; ev.data.u64=0x1234;
  if(epoll_ctl(epfd,EPOLL_CTL_ADD,efd,&ev)){perror("epoll_ctl");return 1;}
  int slow=epfd;
  if(mode==1) slow=devnull;
  // log fd high? stdout used for output keep fd1? dup2 will overwrite fd1 if needed, fine (we print after)
  int saved_out=fcntl(1,F_DUPFD_CLOEXEC,400);
  int dn_hi=fcntl(devnull,F_DUPFD_CLOEXEC,400);
  int ep_hi=fcntl(epfd,F_DUPFD_CLOEXEC,400);
  // mark needed
  int need[NFDS]; memset(need,0,sizeof need);
  uint64_t *sets[3]={in_t,out_t,ex_t};
  for(int s=0;s<3;s++) for(int w=0;w<WORDS;w++){
    uint64_t v=sets[s][w];
    for(int b=0;b<64;b++) if((v>>b)&1ULL) need[w*64+b]=1;
  }
  // ensure all 128..319 open for mode>=1 (because templates)
  for(int fd=0;fd<NFDS;fd++){
    if(!need[fd]) continue;
    int src = (mode>=2 && fd>=128) ? ep_hi : dn_hi;
    dup2(src,fd);
  }
  // loop pselect, measure duration distribution
  long N=0; uint64_t t0=rdns(), tend;
  uint64_t min=~0ULL, max=0, sum=0;
  uint64_t dummy_start=0;
  struct timespec ts; clock_gettime(CLOCK_MONOTONIC,&ts);
  double endtime = ts.tv_sec + ts.tv_nsec/1e9 + secs;
  while(1){
    memcpy(in_c,in_t,sizeof in_t); memcpy(out_c,out_t,sizeof out_t); memcpy(ex_c,ex_t,sizeof ex_t);
    uint64_t a=rdns();
    long r=syscall(SYS_pselect6,NFDS,in_c,out_c,ex_c,NULL,NULL);
    uint64_t b=rdns();
    (void)r;
    uint64_t d=b-a; if(d<min)min=d; if(d>max)max=d; sum+=d; N++;
    if((N&0xff)==0){
      clock_gettime(CLOCK_MONOTONIC,&ts);
      if(ts.tv_sec+ts.tv_nsec/1e9>=endtime) break;
    }
  }
  tend=rdns();
  // cntvct frequency ~19.2MHz? print ticks; device cntfrq can read
  uint64_t frq; __asm__ __volatile__("mrs %0, cntfrq_el0":"=r"(frq));
  long total_ns = (long)((__int128)(tend-t0)*1000000000ULL/(frq?frq:1));
  printf("mode=%d N=%ld total_ms=%.3f avg_us=%.3f min_us=%.3f max_us=%.3f cntfrq=%llu\n",
     mode,N,total_ns/1e6,(double)total_ns/N/1000.0,
     (double)min*1e6/(frq?frq:1)/1000.0,(double)max*1e6/(frq?frq:1)/1000.0,(unsigned long long)frq);
  dprintf(saved_out,"mode=%d N=%ld avg_us=%.3f min_us=%.3f max_us=%.3f\n",mode,N,
     (double)total_ns/N/1000.0,(double)min*1e6/(frq?frq:1)/1000.0,(double)max*1e6/(frq?frq:1)/1000.0);
  return 0;
}
