package javaposse.jobdsl.plugin;

import hudson.model.AbstractItem;
import hudson.model.Action;
import hudson.model.InvisibleAction;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Run;
import java.io.PrintStream;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javaposse.jobdsl.dsl.DslException;
import javaposse.jobdsl.plugin.actions.GeneratedConfigFilesAction;
import javaposse.jobdsl.plugin.actions.GeneratedJobsAction;
import javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedUserContentsAction;
import javaposse.jobdsl.plugin.actions.GeneratedViewsAction;
import jenkins.model.RunAction2;
import jenkins.tasks.SimpleBuildStep;

/** Proposed configuration lives only for the duration of one Job DSL step. */
final class DryRun {
    private final PrintStream log;
    private final Item seed;
    private final LookupStrategy lookup;
    private final Map<String, String> configs = new HashMap<>();
    private final Set<String> folders = new HashSet<>();
    private final Map<String, Job<?, ?>> renames = new HashMap<>();

    DryRun(PrintStream log, Item seed, LookupStrategy lookup) {
        this.log = log;
        this.seed = seed;
        this.lookup = lookup;
    }

    private String key(String path) {
        String name = lookup.getFullName(seed, path);
        if (name == null) {
            throw new DslException("Invalid path " + path);
        }
        return name.startsWith("/") ? name.substring(1) : name;
    }

    boolean hasParent(String path) {
        String fullName = key(path);
        int slash = fullName.lastIndexOf('/');
        return slash > 0 && folders.contains(fullName.substring(0, slash));
    }

    String getConfig(String path) {
        return configs.get(key(path));
    }

    void record(javaposse.jobdsl.dsl.Item item, String config, boolean create) {
        String path = item.getName();
        String name = key(path);
        boolean first = configs.put(name, config) == null;
        if (item instanceof javaposse.jobdsl.dsl.Folder) {
            folders.add(name);
        }
        report(create && first ? "create item" : "update item", path);
    }

    void rename(Job<?, ?> from, String to) {
        if (lookup.getParent(seed, to) == null && !hasParent(to)) {
            throw new DslException(String.format(Messages.RenameJobMatching_UnknownParent(), from.getFullName(), to));
        }
        renames.put(key(to), from);
        report("rename", from.getFullName() + " to " + to);
    }

    AbstractItem renamedItem(String path) {
        return renames.get(key(path));
    }

    boolean wasRenamed(Item item) {
        return renames.containsValue(item);
    }

    void report(String operation, String name) {
        log.println("Would " + operation + " " + name);
    }

    // Jenkins derives project actions from the last successful build. Keep the previous
    // generation history reachable without recording the preview as generated items.
    static final class History extends InvisibleAction implements RunAction2, SimpleBuildStep.LastBuildAction {
        private transient Run<?, ?> owner;

        @Override
        public void onAttached(Run<?, ?> run) {
            owner = run;
        }

        @Override
        public void onLoad(Run<?, ?> run) {
            owner = run;
        }

        @Override
        public Collection<? extends Action> getProjectActions() {
            if (owner.getAction(GeneratedJobsBuildAction.class) != null) {
                return List.of();
            }
            Job<?, ?> job = owner.getParent();
            return List.of(
                    new GeneratedJobsAction(job),
                    new GeneratedViewsAction(job),
                    new GeneratedConfigFilesAction(job),
                    new GeneratedUserContentsAction(job));
        }
    }
}
