package javaposse.jobdsl.plugin;

import hudson.AbortException;
import hudson.model.Item;
import hudson.model.ItemGroup;
import hudson.model.Job;
import hudson.model.TaskListener;
import hudson.security.ACL;
import hudson.security.ACLContext;
import jenkins.model.Jenkins;
import org.jvnet.hudson.plugins.shelveproject.ShelveProjectTask;

final class JobShelver {
    private JobShelver() {}

    static void shelve(Item item, TaskListener listener) throws AbortException {
        Jenkins.get().checkPermission(Item.DELETE);
        item.checkPermission(Item.DELETE);
        if (item instanceof ItemGroup<?> group && hasChildren(group)) {
            listener.getLogger().println("Keeping non-empty folder " + item.getFullName());
            return;
        }
        if (item instanceof Job<?, ?> job && (job.isBuilding() || job.isInQueue())) {
            throw new AbortException("Cannot shelve " + item.getFullName() + " while it is building or queued.");
        }

        // Run one archive at a time under the seed's authentication without waiting on the build queue.
        new ShelveProjectTask(item).createExecutable().run();
        // Shelve Project logs archive and deletion errors internally and returns normally in both cases.
        if (item.getParent().getItem(item.getName()) != null) {
            throw new AbortException("Failed to shelve " + item.getFullName() + ". See the Jenkins log for details.");
        }
        listener.getLogger().println("Shelved " + item.getFullName());
    }

    private static boolean hasChildren(ItemGroup<?> group) {
        // Include children the seed cannot see. Never archive or delete them through their parent.
        try (ACLContext ignored = ACL.as2(ACL.SYSTEM2)) {
            return !group.getItems().isEmpty();
        }
    }
}
