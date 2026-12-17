package javaposse.jobdsl.plugin.details;

import hudson.model.Actionable;
import javaposse.jobdsl.plugin.Messages;
import jenkins.model.details.Detail;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/**
 * Tells that a generated item has been changed manually since its seed job generated it.
 */
@Restricted(NoExternalUse.class)
public class ConfigChangedDetail extends Detail {

    ConfigChangedDetail(Actionable generated) {
        super(generated);
    }

    @Override
    public String getIconClassName() {
        return "symbol-warning-outline";
    }

    @Override
    public String getDisplayName() {
        return Messages.ConfigChangedDetail_DisplayName();
    }
}
