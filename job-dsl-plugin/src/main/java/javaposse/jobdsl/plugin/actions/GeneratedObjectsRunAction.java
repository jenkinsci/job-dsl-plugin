package javaposse.jobdsl.plugin.actions;

import hudson.model.Run;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import jenkins.model.RunAction2;
import jenkins.tasks.SimpleBuildStep;

public abstract class GeneratedObjectsRunAction<T> implements RunAction2, SimpleBuildStep.LastBuildAction {
    // XStream reads this field directly while saving a build. Never mutate a published set.
    private volatile Set<T> modifiedObjects;
    protected transient Run owner;

    GeneratedObjectsRunAction(Collection<T> modifiedObjects) {
        this.modifiedObjects = new LinkedHashSet<>(modifiedObjects);
    }

    @Override
    public String getIconFileName() {
        return null;
    }

    @Override
    public String getDisplayName() {
        return null;
    }

    @Override
    public String getUrlName() {
        return null;
    }

    @Override
    public void onLoad(Run<?, ?> run) {
        onAttached(run);
    }

    @Override
    public void onAttached(Run run) {
        owner = run;
    }

    @SuppressWarnings("ConstantConditions") // modifiedObjects can be null when this is deserialized by XStream
    public Collection<T> getModifiedObjects() {
        Set<T> snapshot = modifiedObjects;
        return snapshot == null ? null : new TreeSet<>(snapshot);
    }

    synchronized void setModifiedObjects(Collection<T> modifiedObjects) {
        this.modifiedObjects = new LinkedHashSet<>(modifiedObjects);
    }

    public synchronized void addModifiedObjects(Collection<T> modifiedObjects) {
        if (this.modifiedObjects == null) {
            throw new IllegalStateException(
                    "Modified object should not be null. Probably wrong state after serialization/deserialization");
        }
        if (!modifiedObjects.isEmpty()) {
            Set<T> updated = new LinkedHashSet<>(this.modifiedObjects);
            updated.addAll(modifiedObjects);
            this.modifiedObjects = updated;
        }
    }
}
