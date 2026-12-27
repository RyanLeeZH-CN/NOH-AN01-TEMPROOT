          g_milestone = 32;
          int cf = open("/proc/self/attr/current", O_RDONLY|O_CLOEXEC);
          int cerr = errno;
          if (cf < 0) return 50 + (cerr > 30 ? 30 : cerr);
          char ctx[80];
          memset(ctx, 0, sizeof(ctx));
          ssize_t cn = read(cf, ctx, 79);
          int crerr = errno;
          close(cf);
          if (cn <= 0) return 90 + (crerr > 15 ? 15 : crerr);
          if (strncmp(ctx, "u:r:kernel", 10) == 0) return 200;
          if (strncmp(ctx, "u:r:shell", 9) == 0) return 201;
          if (strncmp(ctx, "u:r:init", 8) == 0) return 202;
          if (strncmp(ctx, "u:r:su", 6) == 0) return 203;
          if (strncmp(ctx, "u:r:untrusted", 13) == 0) return 204;
          return 210 + (int)(unsigned char)ctx[2];   /* e.g. 'r' if u:r:xxx */
        }
