// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.app.ActivityManager;
import android.app.TaskInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import android.view.Display;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Reads ActivityTaskManager root tasks per display to confirm task isolation and detect physical-screen leaks. */
final class DisplayContentInspector {
    private static final String TAG = "DisplayContentInspector";
    private static final int MAX_AUDIO_TASKS = 256;

    private DisplayContentInspector() {}

    // EngineMain verifies the installed host UID in this same user before accepting commands.
    static int engineUserId() throws ReflectiveOperationException {
        return (int) UserHandle.class.getMethod("getIdentifier").invoke(Process.myUserHandle());
    }

    /** A mirrored app in another profile can have exactly the same package AND activity name. */
    static boolean belongsToUser(int expected, int rootUser, int[] taskIds, int[] taskUsers) {
        if (expected < 0 || rootUser != expected) return false;
        if (taskIds == null || taskIds.length == 0) return true;
        if (taskUsers == null || taskUsers.length != taskIds.length) return false;
        for (int user : taskUsers) if (user != expected) return false;
        return true;
    }

    private static boolean belongsToUser(Object root, int expected) throws ReflectiveOperationException {
        Class<?> type = root.getClass();
        int[] ids = (int[]) type.getField("childTaskIds").get(root);
        int[] users = ids == null || ids.length == 0 ? null : (int[]) type.getField("childTaskUserIds").get(root);
        return belongsToUser(expected, type.getField("userId").getInt(root), ids, users);
    }

    static boolean isEngineUserUid(int uid) {
        return uid >= Process.FIRST_APPLICATION_UID && Process.myUserHandle().equals(UserHandle.getUserHandleForUid(uid));
    }

    enum AudioTask { VIRTUAL, AMBIGUOUS, OTHER_USER }

    static AudioTask audioTask(int user, int display, int taskUser, int taskDisplay,
                               String base, String top, String origin, String entry) {
        // A clone in another profile plays under a different UID. An unknown user is not safe to ignore.
        if (user >= 0 && taskUser >= 0 && taskUser != user) return AudioTask.OTHER_USER;
        if (user >= 0 && taskUser == user && taskDisplay == display && base != null && base.equals(top)
                && (origin == null || origin.equals(base)) && (entry == null || entry.equals(base))) {
            return AudioTask.VIRTUAL;
        }
        return AudioTask.AMBIGUOUS;
    }

    /** Package ownership must be unambiguous because an audio mix routes the whole UID. */
    static Set<String> audioPackages(ActivityManager manager, int displayId, Set<String> allowed, String homePackage) {
        if (manager == null || displayId <= Display.DEFAULT_DISPLAY || allowed.isEmpty()) return Set.of();
        try {
            List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(MAX_AUDIO_TASKS);
            if (tasks == null || tasks.size() >= MAX_AUDIO_TASKS) return Set.of();
            var displayField = TaskInfo.class.getField("displayId");
            var userField = TaskInfo.class.getField("userId");
            int engineUser = engineUserId();
            Set<String> virtual = new HashSet<>();
            Set<String> ambiguous = new HashSet<>();
            for (ActivityManager.RunningTaskInfo task : tasks) {
                if (!task.isRunning) continue;
                String base = packageName(task.baseActivity);
                String top = packageName(task.topActivity);
                String origin = packageName(task.origActivity);
                String entry = packageName(task.baseIntent == null ? null : task.baseIntent.getComponent());
                AudioTask scope = audioTask(engineUser, displayId, userField.getInt(task), displayField.getInt(task),
                        base, top, origin, entry);
                if (scope == AudioTask.OTHER_USER) continue;
                if (scope == AudioTask.VIRTUAL) {
                    if (allowed.contains(base) && !homePackage.equals(base)) virtual.add(base);
                } else {
                    ambiguous.add(base);
                    ambiguous.add(top);
                    ambiguous.add(origin);
                    ambiguous.add(entry);
                }
            }
            virtual.removeAll(ambiguous);
            return virtual;
        } catch (ReflectiveOperationException | RuntimeException error) {
            return Set.of();
        }
    }

    private static String packageName(ComponentName component) {
        return component == null ? null : component.getPackageName();
    }

    static JSONArray virtualTasks(int displayId, ComponentName home) throws ReflectiveOperationException, JSONException {
        JSONArray result = new JSONArray();
        for (Task task : tasksOnDisplay(displayId)) {
            if (!home.equals(task.component)) {
                result.put(new JSONObject().put("id", task.id).put("component", task.component.flattenToString())
                        .put("active", task.visible));
            }
        }
        return result;
    }

    static boolean closeVirtualTask(int displayId, int taskId, ComponentName component, ComponentName home)
            throws ReflectiveOperationException {
        if (component == null || home.equals(component) || displayId <= Display.DEFAULT_DISPLAY) return false;
        boolean matches = tasksOnDisplay(displayId).stream().anyMatch(task -> task.id == taskId && component.equals(task.component));
        if (!matches) return false;
        Method remove = Class.forName("android.app.IActivityTaskManager").getMethod("removeTask", int.class);
        boolean removed = Boolean.TRUE.equals(remove.invoke(taskManager(), taskId));
        if (!removed) return false;
        String pkg = component.getPackageName();
        if (shouldForceStopPackage(pkg, home.getPackageName(), hasOtherTaskForPackageOnDisplay(displayId, pkg, taskId),
                hasVisibleTaskOnDefaultDisplay(pkg))) {
            forceStopPackage(pkg);
        }
        return true;
    }

    static boolean shouldForceStopPackage(
            String packageName,
            String homePackageName,
            boolean hasRemainingTaskOnVirtualDisplay,
            boolean hasVisibleTaskOnDefaultDisplay
    ) {
        return packageName != null
                && !packageName.isEmpty()
                && !packageName.equals(homePackageName)
                && !hasRemainingTaskOnVirtualDisplay
                && !hasVisibleTaskOnDefaultDisplay;
    }

    private static boolean hasOtherTaskForPackageOnDisplay(int displayId, String packageName, int excludeTaskId) {
        try {
            for (Task task : tasksOnDisplay(displayId)) {
                if (task.id != excludeTaskId && packageName.equals(task.component.getPackageName())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasVisibleTaskOnDefaultDisplay(String packageName) {
        try {
            List<?> roots = rootTasks(Display.DEFAULT_DISPLAY);
            if (roots == null) return false;
            for (Object root : roots) {
                if (root == null) continue;
                Class<?> type = root.getClass();
                if (type.getField("displayId").getInt(root) != Display.DEFAULT_DISPLAY) continue;
                if (!type.getField("visible").getBoolean(root)) continue;
                ComponentName base = (ComponentName) type.getField("baseActivity").get(root);
                ComponentName top = (ComponentName) type.getField("topActivity").get(root);
                if (packageName.equals(packageName(base)) || packageName.equals(packageName(top))) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void forceStopPackage(String packageName) {
        try {
            int userId = engineUserId();
            Object am = ActivityManager.class.getMethod("getService").invoke(null);
            if (am != null) {
                am.getClass().getMethod("forceStopPackage", String.class, int.class).invoke(am, packageName, userId);
                return;
            }
        } catch (Throwable error) {
            Log.w(TAG, "IActivityManager.forceStopPackage failed for " + packageName + ", falling back to am", error);
        }
        try {
            java.lang.Process process = new ProcessBuilder("/system/bin/am", "force-stop",
                    "--user", String.valueOf(engineUserId()), packageName)
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (Throwable error) {
            Log.w(TAG, "am force-stop failed for " + packageName, error);
        }
    }

    /** Brings a task already on the virtual display back to the front, as a phone's recents screen does. */
    static boolean openVirtualTask(int displayId, int taskId, ComponentName component, ComponentName home)
            throws ReflectiveOperationException {
        if (component == null || home.equals(component) || displayId <= Display.DEFAULT_DISPLAY) return false;
        boolean matches = tasksOnDisplay(displayId).stream().anyMatch(task -> task.id == taskId && component.equals(task.component));
        if (!matches) return false;
        Object manager = taskManager();
        for (Method method : Class.forName("android.app.IActivityTaskManager").getMethods()) {
            if (!method.getName().equals("moveTaskToFront")) continue;
            Class<?>[] types = method.getParameterTypes();
            // moveTaskToFront(IApplicationThread caller, String callingPackage, int taskId, int flags, Bundle options)
            if (types.length == 5 && types[1] == String.class && types[2] == int.class) {
                method.invoke(manager, null, "com.android.shell", taskId, 0, null);
                return true;
            }
        }
        return false;
    }

    /** Finds a root task belonging to [packageName] on [displayId], or -1 if none exists. */
    static int findRootTaskForPackage(int displayId, String packageName) {
        if (packageName == null || packageName.isEmpty() || displayId < Display.DEFAULT_DISPLAY) return -1;
        try {
            for (Task task : tasksOnDisplay(displayId)) {
                if (packageName.equals(task.component.getPackageName())) {
                    return task.id;
                }
            }
            // Fallback: inspect topActivity of root tasks in case baseIntent has no explicit component.
            int user = engineUserId();
            for (Object root : rootTasks(displayId)) {
                if (root == null || !belongsToUser(root, user)) continue;
                Class<?> type = root.getClass();
                if (type.getField("displayId").getInt(root) != displayId) continue;
                Object top = type.getField("topActivity").get(root);
                if (top instanceof ComponentName && packageName.equals(((ComponentName) top).getPackageName())) {
                    return type.getField("taskId").getInt(root);
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    enum RootTaskDecision { ALLOW, SKIP, DENY }

    /** A drawn task is permitted only when both its visible activity and its task origin are known. */
    static boolean isAllowedContent(int displayId, Set<String> packages, ComponentName home, String systemDialogPackage) {
        return allowedForeground(displayId, packages, home, systemDialogPackage) != null;
    }

    static ComponentName allowedForeground(int displayId, Set<String> packages, ComponentName home, String systemDialogPackage) {
        if (displayId <= Display.DEFAULT_DISPLAY) return null;
        try {
            List<?> roots = rootTasks(displayId);
            if (roots == null) return null;
            int user = engineUserId();
            boolean hasAllowedNonDialogTask = false;
            for (Object root : roots) {
                if (root == null) continue;
                Class<?> type = root.getClass();
                if (type.getField("displayId").getInt(root) != displayId) return null;
                ComponentName base = (ComponentName) type.getField("baseActivity").get(root);
                if (isAllowedActivity(base, packages, home) && !home.equals(base) && belongsToUser(root, user)) {
                    hasAllowedNonDialogTask = true;
                    break;
                }
            }
            ComponentName foreground = null;
            for (Object root : roots) {
                if (root == null) continue;
                Class<?> type = root.getClass();
                if (type.getField("displayId").getInt(root) != displayId) return null;
                if (!type.getField("visible").getBoolean(root)) continue;
                ComponentName base = (ComponentName) type.getField("baseActivity").get(root);
                ComponentName top = (ComponentName) type.getField("topActivity").get(root);
                int count = activities(root);
                int[] children = (int[]) type.getField("childTaskIds").get(root);
                String[] childNames = childTaskNames(type, root);
                RootTaskDecision decision = evaluateVisibleRootTask(
                        packageName(base), className(base),
                        packageName(top), className(top),
                        count, children, childNames, packages,
                        home.getPackageName(), home.getClassName(),
                        systemDialogPackage, hasAllowedNonDialogTask);
                if (decision == RootTaskDecision.DENY) return null;
                if (decision == RootTaskDecision.SKIP) continue;
                if (!belongsToUser(root, user)) return null;
                if (foreground == null) foreground = top;
            }
            return foreground;
        } catch (ReflectiveOperationException | RuntimeException error) {
            return null;
        }
    }

    private static String[] childTaskNames(Class<?> type, Object root) {
        try {
            Object value = type.getField("childTaskNames").get(root);
            return value instanceof String[] ? (String[]) value : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static String className(ComponentName component) {
        return component == null ? null : component.getClassName();
    }

    static RootTaskDecision evaluateVisibleRootTask(
            String basePackage,
            String baseClass,
            String topPackage,
            String topClass,
            int activityCount,
            int[] childTaskIds,
            String[] childTaskNames,
            Set<String> packages,
            String homePackage,
            String homeClass,
            String systemDialogPackage,
            boolean hasAllowedNonDialogTask
    ) {
        // Ignore empty organizer/container root tasks that host no activities on screen.
        if (activityCount <= 0 && basePackage == null && topPackage == null) {
            return RootTaskDecision.SKIP;
        }
        // Multi-child containers (tablets / foldables / desktop windowing): allow only if every child task
        // is explicitly identified and permitted; deny if names are missing or any child is unapproved.
        if (childTaskIds != null && childTaskIds.length > 1) {
            if (childTaskNames == null || childTaskNames.length != childTaskIds.length) {
                return RootTaskDecision.DENY;
            }
            for (String childName : childTaskNames) {
                if (childName == null || childName.isEmpty()) return RootTaskDecision.DENY;
                int slash = childName.indexOf('/');
                String childPkg = slash > 0 ? childName.substring(0, slash) : childName;
                String childCls = slash > 0 && slash + 1 < childName.length() ? childName.substring(slash + 1) : null;
                if (childCls != null && childCls.startsWith(".")) childCls = childPkg + childCls;
                boolean childAllowed = isAllowedActivity(childPkg, childCls, packages, homePackage, homeClass);
                boolean childSystemDialog = hasAllowedNonDialogTask
                        && systemDialogPackage != null && !systemDialogPackage.isEmpty()
                        && systemDialogPackage.equals(childPkg);
                if (!childAllowed && !childSystemDialog) {
                    return RootTaskDecision.DENY;
                }
            }
        }
        boolean baseAllowed = isAllowedActivity(basePackage, baseClass, packages, homePackage, homeClass);
        boolean topAllowed = isAllowedActivity(topPackage, topClass, packages, homePackage, homeClass);
        if (baseAllowed && topAllowed) {
            return RootTaskDecision.ALLOW;
        }
        boolean topIsSystemDialog = systemDialogPackage != null && !systemDialogPackage.isEmpty()
                && systemDialogPackage.equals(topPackage);
        if (topIsSystemDialog && (baseAllowed
                || (hasAllowedNonDialogTask && systemDialogPackage.equals(basePackage)))) {
            return RootTaskDecision.ALLOW;
        }
        return RootTaskDecision.DENY;
    }

    static int leafTaskId(int taskId, int[] childTaskIds) {
        if (childTaskIds == null || childTaskIds.length == 0) {
            return taskId > 0 ? taskId : -1;
        }
        // Only a single-task leaf can be safely managed; removing a multi-child container could close other tasks.
        return childTaskIds.length == 1 && childTaskIds[0] > 0 ? childTaskIds[0] : -1;
    }

    private static boolean isAllowedActivity(ComponentName component, Set<String> packages, ComponentName home) {
        return component != null && (component.equals(home) || packages.contains(component.getPackageName()));
    }

    private static boolean isAllowedActivity(
            String pkg, String cls, Set<String> packages, String homePackage, String homeClass) {
        if (pkg == null) return false;
        if (pkg.equals(homePackage) && cls != null && cls.equals(homeClass)) return true;
        return packages.contains(pkg);
    }

    private static List<Task> tasksOnDisplay(int displayId) throws ReflectiveOperationException {
        List<Task> result = new ArrayList<>();
        if (displayId <= Display.DEFAULT_DISPLAY) return result;
        int user = engineUserId();
        for (Object root : rootTasks(displayId)) {
            if (root == null || !belongsToUser(root, user)) continue;
            Class<?> type = root.getClass();
            if (type.getField("displayId").getInt(root) != displayId) continue;
            int rootId = type.getField("taskId").getInt(root);
            int[] children = (int[]) type.getField("childTaskIds").get(root);
            int taskId = leafTaskId(rootId, children);
            if (taskId <= 0) continue;
            Intent intent = (Intent) type.getField("baseIntent").get(root);
            ComponentName component = intent == null ? null : intent.getComponent();
            if (component == null) component = (ComponentName) type.getField("baseActivity").get(root);
            if (component != null) result.add(new Task(taskId, component, type.getField("visible").getBoolean(root)));
        }
        return result;
    }

    private static final class Task {
        final int id;
        final ComponentName component;
        final boolean visible;

        Task(int id, ComponentName component, boolean visible) {
            this.id = id;
            this.component = component;
            this.visible = visible;
        }
    }

    static final class Snapshot {
        final boolean querySucceeded;
        final int activityCount;
        final String topComponent;
        final String topPackage;
        final String defaultTopComponent;
        final String defaultTopPackage;

        Snapshot(
                boolean querySucceeded,
                int activityCount,
                String topComponent,
                String defaultTopComponent
        ) {
            this.querySucceeded = querySucceeded;
            this.activityCount = activityCount;
            this.topComponent = topComponent;
            this.topPackage = packageOf(topComponent);
            this.defaultTopComponent = defaultTopComponent;
            this.defaultTopPackage = packageOf(defaultTopComponent);
        }

        private static String packageOf(String component) {
            if (component == null) {
                return null;
            }
            int slash = component.indexOf('/');
            return slash > 0 ? component.substring(0, slash) : null;
        }
    }

    static Snapshot inspect(int virtualDisplayId) {
        if (virtualDisplayId <= Display.DEFAULT_DISPLAY) {
            return new Snapshot(false, 0, null, null);
        }
        try {
            List<?> virtualTasks = rootTasks(virtualDisplayId);
            int count = activityCount(virtualTasks, virtualDisplayId);
            String top = topComponent(virtualTasks);
            String defaultTop = null;
            try {
                defaultTop = topComponent(rootTasks(Display.DEFAULT_DISPLAY));
            } catch (Throwable ignored) {
            }
            return new Snapshot(true, count, top, defaultTop);
        } catch (Throwable error) {
            return new Snapshot(false, 0, null, null);
        }
    }

    private static List<?> rootTasks(int displayId) throws ReflectiveOperationException {
        Class<?> managerClass = Class.forName("android.app.IActivityTaskManager");
        Method query;
        try {
            query = managerClass.getMethod("getAllRootTaskInfosOnDisplay", int.class);
        } catch (NoSuchMethodException stackInventory) {
            query = managerClass.getMethod("getAllStackInfosOnDisplay", int.class);
        }
        return (List<?>) query.invoke(taskManager(), displayId);
    }

    private static Object taskManager() throws ReflectiveOperationException {
        return Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
    }

    private static int activityCount(List<?> rootTasks, int displayId) throws ReflectiveOperationException {
        if (rootTasks == null) {
            return 0;
        }
        int count = 0;
        for (Object task : rootTasks) {
            if (task == null || task.getClass().getField("displayId").getInt(task) != displayId) {
                throw new IllegalArgumentException("Root task display mismatch");
            }
            int activities = activities(task);
            if (activities > 0) {
                count = Math.addExact(count, activities);
            }
        }
        return count;
    }

    private static String topComponent(List<?> rootTasks) throws ReflectiveOperationException {
        if (rootTasks == null) {
            return null;
        }
        for (Object root : rootTasks) {
            if (root == null || !root.getClass().getField("visible").getBoolean(root)) {
                continue;
            }
            Object component = root.getClass().getField("topActivity").get(root);
            if (component != null) {
                return (String) component.getClass().getMethod("flattenToShortString").invoke(component);
            }
        }
        return null;
    }

    private static int activities(Object task) throws ReflectiveOperationException {
        try {
            return task.getClass().getField("numActivities").getInt(task);
        } catch (NoSuchFieldException stackInfo) {
            int[] taskIds = (int[]) task.getClass().getField("taskIds").get(task);
            return taskIds == null ? 0 : taskIds.length;
        }
    }
}
