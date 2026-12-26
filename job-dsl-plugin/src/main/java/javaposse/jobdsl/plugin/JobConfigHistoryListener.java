package javaposse.jobdsl.plugin;

import hudson.Extension;
import hudson.ExtensionList;
import hudson.PluginWrapper;
import hudson.diagnosis.OldDataMonitor;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.TopLevelItem;
import hudson.model.listeners.ItemListener;
import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.Jenkins;
import jenkins.model.ModifiableTopLevelItemGroup;

/**
 * Job Config History takes its first snapshot inside createProjectFromXML, before that method returns.
 * Run before its default-priority listener, and only for the job this seed is creating.
 */
@Extension(ordinal = 1)
public final class JobConfigHistoryListener extends ItemListener {
    private static final Logger LOGGER = Logger.getLogger(JobConfigHistoryListener.class.getName());
    private static final ThreadLocal<Creation> CREATING = new ThreadLocal<>();

    private record Creation(ModifiableTopLevelItemGroup parent, String name) {}

    static TopLevelItem createProjectFromXML(ModifiableTopLevelItemGroup parent, String name, InputStream xml)
            throws IOException {
        PluginWrapper history = Jenkins.get().getPluginManager().getPlugin("jobConfigHistory");
        if (history == null || !history.isActive()) {
            return parent.createProjectFromXML(name, xml);
        }

        Creation previous = CREATING.get();
        CREATING.set(new Creation(parent, name));
        try {
            return parent.createProjectFromXML(name, xml);
        } finally {
            if (previous == null) {
                CREATING.remove();
            } else {
                CREATING.set(previous);
            }
        }
    }

    @Override
    public void onCreated(Item item) {
        Creation creation = CREATING.get();
        if (creation == null
                || !(item instanceof Job<?, ?> job)
                || creation.parent() != job.getParent()
                || !creation.name().equals(job.getName())) {
            return;
        }

        // Keep the supplied XML if Jenkins could not load all of its fields.
        OldDataMonitor monitor = ExtensionList.lookupSingleton(OldDataMonitor.class);
        if (monitor.isActivated() && monitor.getData().containsKey(job)) {
            return;
        }
        try {
            // Use the same serialization as AbstractItem.save() without firing a second change event.
            job.getConfigFile().write(job);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Could not normalize the initial configuration for " + job.getFullName(), e);
        }
    }
}
