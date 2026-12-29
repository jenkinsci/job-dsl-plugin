package javaposse.jobdsl.plugin.actions;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import javaposse.jobdsl.plugin.LookupStrategy;

/**
 * Generated objects which are identified by a path. The lookup strategy defines what a relative path refers to.
 */
public abstract class GeneratedPathsRunAction<T> extends GeneratedObjectsRunAction<T> {
    protected volatile LookupStrategy lookupStrategy;

    // False for builds of older versions, which stored the paths of all steps with the strategy of the first step.
    private final boolean singleLookupStrategy;

    GeneratedPathsRunAction(Collection<T> modifiedObjects, LookupStrategy lookupStrategy) {
        super(modifiedObjects);
        this.lookupStrategy = lookupStrategy;
        this.singleLookupStrategy = true;
    }

    /**
     * Returns the lookup strategy for all paths, or the given one if the build didn't store enough information.
     */
    public LookupStrategy getLookupStrategy(LookupStrategy fallback) {
        return singleLookupStrategy ? lookupStrategy : fallback;
    }

    /**
     * Returns the lookup strategies which may have been used for the paths.
     */
    public Set<LookupStrategy> getPossibleLookupStrategies() {
        return singleLookupStrategy ? EnumSet.of(lookupStrategy) : EnumSet.allOf(LookupStrategy.class);
    }

    /**
     * Adds the objects of another step. If the steps have different lookup strategies, relative paths for the Jenkins
     * root are changed to absolute paths. Those are the same for all strategies, so that the paths of all steps can be
     * looked up from the seed job.
     */
    public synchronized void addModifiedObjects(Collection<T> modifiedObjects, LookupStrategy lookupStrategy) {
        if (singleLookupStrategy && lookupStrategy != this.lookupStrategy) {
            if (lookupStrategy == LookupStrategy.JENKINS_ROOT) {
                addModifiedObjects(toAbsolutePaths(modifiedObjects));
                return;
            }
            setModifiedObjects(toAbsolutePaths(getModifiedObjects()));
            this.lookupStrategy = lookupStrategy;
        }
        addModifiedObjects(modifiedObjects);
    }

    private Collection<T> toAbsolutePaths(Collection<T> objects) {
        return objects.stream()
                .map(object -> getPath(object).startsWith("/") ? object : withPath(object, "/" + getPath(object)))
                .toList();
    }

    protected abstract String getPath(T object);

    protected abstract T withPath(T object, String path);
}
