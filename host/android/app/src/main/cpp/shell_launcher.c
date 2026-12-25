// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

#include <fcntl.h>
#include <grp.h>
#include <stdbool.h>
#include <stdio.h>
#include <string.h>
#include <sys/capability.h>
#include <sys/prctl.h>
#include <unistd.h>

enum { SHELL_ID = 2000, SYSTEM_ID = 1000, INET_GROUP = 3003, MAX_SHELL_GROUPS = 64 };
static const char SHELL_SECONTEXT[] = "u:r:shell:s0";
// The Android ADB shell's supplementary groups, including inet for network access.
static const gid_t shell_groups[] = {
    1004, 1007, 1011, 1015, 1028, 1078, 1079, 3001, 3002, INET_GROUP, 3006, 3009, 3011, 3012,
};
enum { SHELL_GROUP_COUNT = sizeof(shell_groups) / sizeof(shell_groups[0]) };

static bool has_shell_groups(void) {
    // Android releases and OEMs may add or omit optional shell supplementary groups.
    // Query the actual count first, require inet, and reject root or system groups.
    int count = getgroups(0, NULL);
    if (count <= 0 || count > MAX_SHELL_GROUPS) return false;
    gid_t groups[MAX_SHELL_GROUPS];
    count = getgroups(count, groups);
    if (count <= 0) return false;
    bool has_inet = false;
    for (int i = 0; i < count; i++) {
        if (groups[i] < SYSTEM_ID || groups[i] == SYSTEM_ID) return false;
        if (groups[i] == INET_GROUP) has_inet = true;
    }
    return has_inet;
}

static bool has_shell_ids(void) {
    uid_t real_uid, effective_uid, saved_uid;
    gid_t real_gid, effective_gid, saved_gid;
    return getresuid(&real_uid, &effective_uid, &saved_uid) == 0 &&
           getresgid(&real_gid, &effective_gid, &saved_gid) == 0 &&
           real_uid == SHELL_ID && effective_uid == SHELL_ID && saved_uid == SHELL_ID &&
           real_gid == SHELL_ID && effective_gid == SHELL_ID && saved_gid == SHELL_ID;
}

int main(int argc, char **argv) {
    if (argc != 2) return 1;
    if (geteuid() == 0) {
        // The shell domain cannot change supplementary groups or set IDs. Finish those
        // operations first, then enter the shell domain before NO_NEW_PRIVS and exec.
        int attr_fd = open("/proc/self/attr/current", O_WRONLY | O_CLOEXEC);
        if (attr_fd < 0) {
            perror("remote shell: switch identity");
            return 1;
        }
        if (setgroups(SHELL_GROUP_COUNT, shell_groups) != 0 ||
            setresgid(SHELL_ID, SHELL_ID, SHELL_ID) != 0 ||
            setresuid(SHELL_ID, SHELL_ID, SHELL_ID) != 0) {
            perror("remote shell: switch identity");
            close(attr_fd);
            return 1;
        }
        if (write(attr_fd, SHELL_SECONTEXT, sizeof(SHELL_SECONTEXT)) != sizeof(SHELL_SECONTEXT)) {
            perror("remote shell: switch identity");
            close(attr_fd);
            return 1;
        }
        close(attr_fd);
    }
    if (!has_shell_ids() || !has_shell_groups()) {
        fputs("remote shell: unexpected user or groups\n", stderr);
        return 1;
    }

    // Clear permitted, effective and inheritable capabilities. Clearing the permitted and inheritable
    // sets also clears ambient capabilities. Prevent future execs from granting new privileges.
    struct __user_cap_header_struct header = { .version = _LINUX_CAPABILITY_VERSION_3 };
    struct __user_cap_data_struct empty_caps[_LINUX_CAPABILITY_U32S_3] = {0};
    if (capset(&header, empty_caps) != 0 || prctl(PR_SET_NO_NEW_PRIVS, 1L, 0L, 0L, 0L) != 0) {
        perror("remote shell: drop privileges");
        return 1;
    }
    execl("/system/bin/sh", "sh", "-c", argv[1], (char *) NULL);
    perror("remote shell: start shell");
    return 1;
}
