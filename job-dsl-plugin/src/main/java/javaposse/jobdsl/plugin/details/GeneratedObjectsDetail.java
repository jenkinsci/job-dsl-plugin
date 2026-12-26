package javaposse.jobdsl.plugin.details;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.model.Actionable;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import jenkins.model.details.RelatedItem;
import jenkins.model.details.RelatedItemsDetail;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/**
 * Lists the items, views, config files or user content a seed job or one of its builds generated.
 * The page shows only how many there are, so the entries, with the status of each generated job, are made only when
 * the dialog opens. A seed job can generate thousands of jobs.
 *
 * @param <T> the type of the generated objects
 */
@Restricted(NoExternalUse.class)
public class GeneratedObjectsDetail<T> extends RelatedItemsDetail {

    private final Supplier<List<T>> visibleObjects;
    private final Function<T, RelatedItem> toItem;
    private final IntFunction<String> displayName;
    private List<T> objects;

    /**
     * @param visibleObjects the generated objects that the current user can see
     * @param toItem the entry for one of them
     * @param displayName the display name for the number of objects
     */
    GeneratedObjectsDetail(
            Actionable object,
            Supplier<List<T>> visibleObjects,
            Function<T, RelatedItem> toItem,
            IntFunction<String> displayName) {
        super(object);
        this.visibleObjects = visibleObjects;
        this.toItem = toItem;
        this.displayName = displayName;
    }

    private List<T> objects() {
        if (objects == null) {
            objects = visibleObjects.get();
        }
        return objects;
    }

    @NonNull
    @Override
    protected List<RelatedItem> computeItems() {
        return objects().stream().map(toItem).toList();
    }

    @Override
    public boolean isEmpty() {
        return objects().isEmpty();
    }

    @Override
    public String getIconClassName() {
        return JobDslDetailFactories.ICON;
    }

    @Override
    public String getDisplayName() {
        return displayName.apply(objects().size());
    }
}
