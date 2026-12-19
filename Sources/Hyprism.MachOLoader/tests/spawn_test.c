// Copyright (C) 2026 Hyprism Launcher
// SPDX-License-Identifier: GPL-3.0-only

// Device test: starts processes through the posix_spawn and waitid shims the way .NET 11 does.
//   $CC -Isrc tests/spawn_test.c -o out/spawn-test && adb push out/spawn-test /data/local/tmp/
//   adb shell /data/local/tmp/spawn-test

#define _GNU_SOURCE
#include <stdarg.h>
#include <stdio.h>
#include "../src/signals.c"

void macho_log(const char *tag, const char *fmt, ...) { (void)tag; (void)fmt; }
void macho_describe_address(uintptr_t addr, char *out, size_t size) { snprintf(out, size, "%zx", (size_t)addr); }
int errno_to_apple(int host) { return host; }

static int failures;
#define CHECK(cond) do { if (!(cond)) { failures++; printf("FAIL line %d: %s\n", __LINE__, #cond); } } while (0)

// A script runs in a shell. Without one, grep prints its own signal mask, which a shell would reset.
static int spawn(pid_t *pid, const char *path, const char *script, int out, int extra_flags, int inherit)
{
    struct spawn_request *attr, *actions;
    uint32_t defaults = 1u << 12 /* SIGPIPE */, mask = 1u << 29 /* SIGUSR1 */;
    CHECK(spawn_init(&attr) == 0 && spawn_init(&actions) == 0);
    CHECK(spawn_setflags(&attr, (short)(0xc | extra_flags)) == 0);
    spawn_setsigdefault(&attr, &defaults);
    spawn_setsigmask(&attr, &mask);
    if (out >= 0)
        spawn_adddup2(&actions, out, 1);
    if (inherit >= 0)
        spawn_addinherit(&actions, inherit);
    spawn_addchdir(&actions, "/system");
    char *shell[] = { "sh", "-c", (char *)script, NULL }, *grep[] = { "grep", "SigBlk", "/proc/self/status", NULL }, *envp[] = { "TEST=yes", "PATH=/system/bin", NULL };
    int rc = apple_posix_spawn(pid, path, &actions, &attr, script ? shell : grep, envp);
    spawn_destroy(&attr);
    spawn_destroy(&actions);
    return rc;
}

int main(void)
{
    pid_t pid = 0;
    struct apple_siginfo info = { 0 };
    int p[2], status;
    char text[256] = "";
    pipe2(p, O_CLOEXEC);
    CHECK(spawn(&pid, "/system/bin/sh", "echo $TEST $(pwd); exit 7", p[1], 0, -1) == 0 && pid > 0);
    close(p[1]);
    read(p[0], text, sizeof text - 1);
    close(p[0]);
    CHECK(strcmp(text, "yes /system\n") == 0);
    CHECK(apple_waitid(0, 0, &info, 4 | 0x20) == 0 && info.pid == pid && info.signo == 20 && info.code == 1 && info.status == 7);
    CHECK(waitpid(pid, &status, 0) == pid && WIFEXITED(status) && WEXITSTATUS(status) == 7);
    CHECK(apple_waitid(0, 0, &info, 4 | 1 | 0x20) == -1 && errno == ECHILD);

    CHECK(spawn(&pid, "/system/bin/sh", "sleep 5", -1, 0x400, -1) == 0 && getsid(pid) == pid);
    info.pid = 1;
    CHECK(apple_waitid(0, 0, &info, 4 | 1 | 0x20) == 0 && info.pid == 0);
    kill(pid, SIGKILL);
    CHECK(apple_waitid(1, (id_t)pid, &info, 4) == 0 && info.code == 2 && info.status == 9);

    pipe2(p, O_CLOEXEC);
    CHECK(spawn(&pid, "/system/bin/grep", NULL, p[1], 0, -1) == 0);
    close(p[1]);
    memset(text, 0, sizeof text);
    read(p[0], text, sizeof text - 1);
    close(p[0]);
    waitpid(pid, &status, 0);
    unsigned long long blocked = 0; // Bionic always blocks signal 32 itself
    CHECK(sscanf(text, "SigBlk: %llx", &blocked) == 1 && (blocked & 0x7fffffff) == 1u << (SIGUSR1 - 1));

    int kept = dup(1), dropped = dup(1);
    char script[128];
    snprintf(script, sizeof script, "[ -e /proc/$$/fd/%d ] && [ ! -e /proc/$$/fd/%d ]", kept, dropped);
    CHECK(spawn(&pid, "/system/bin/sh", script, -1, 0x4000, kept) == 0 && waitpid(pid, &status, 0) == pid && status == 0);

    CHECK(spawn(&pid, "/missing", NULL, -1, 0, -1) == ENOENT);
    CHECK(waitpid(-1, &status, WNOHANG) == -1 && errno == ECHILD);
    puts(failures ? "spawn checks failed" : "all spawn checks passed");
    return failures != 0;
}
