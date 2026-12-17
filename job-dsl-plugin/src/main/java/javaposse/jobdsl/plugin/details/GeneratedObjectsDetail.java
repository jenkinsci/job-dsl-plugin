package javaposse.jobdsl.plugin.details;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.model.Actionable;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import jenkins.model.details.RelatedItem;
import jenkins.model.details.RelatedItemsDetail;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/**
 * Lists the items, views, config files or user content a seed job or one of its builds generated.
 */
@Restricted(NoExternalUse.class)
public class GeneratedObjectsDetail extends RelatedItemsDetail {

    private final Supplier<List<RelatedItem>> items;
    private final IntFunction<String> displayName;

    GeneratedObjectsDetail(Actionable object, Supplier<List<RelatedItem>> items, IntFunction<String> displayName) {
        super(object);
        this.items = items;
        this.displayName = displayName;
    }

    @NonNull
    @Override
    protected List<RelatedItem> computeItems() {
        return items.get();
    }

    @Override
    public String getIconClassName() {
        return JobDslDetailFactories.ICON;
    }

    @Override
    public String getDisplayName() {
        return displayName.apply(getItems().size());
    }
}
