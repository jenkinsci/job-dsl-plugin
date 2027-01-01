package javaposse.jobdsl.plugin.details;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Item;
import hudson.model.Job;
import java.util.List;
import javaposse.jobdsl.plugin.Messages;
import javaposse.jobdsl.plugin.actions.SeedJobAction;
import jenkins.management.Badge;
import jenkins.model.annotations.Annotation;
import jenkins.model.annotations.AnnotationFactory;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;
import org.kohsuke.stapler.Stapler;
import org.kohsuke.stapler.StaplerRequest2;

/**
 * Warns that a generated job has been changed manually since its seed job generated it.
 */
@Restricted(NoExternalUse.class)
public class ConfigChangedAnnotation extends Annotation {

    private final Item seedJob;

    ConfigChangedAnnotation(@NonNull Job<?, ?> generated, @CheckForNull Item seedJob) {
        super(generated);
        this.seedJob = seedJob;
    }

    @NonNull
    @Override
    public String getDisplayName() {
        return Messages.ConfigChangedAnnotation_DisplayName();
    }

    @NonNull
    @Override
    public Badge.Severity getSeverity() {
        return Badge.Severity.WARNING;
    }

    /**
     * @return the seed job, if the current user can see it
     */
    public @CheckForNull Item getSeedJob() {
        return seedJob != null && seedJob.hasPermission(Item.READ) ? seedJob : null;
    }

    @CheckForNull
    @Override
    public String getLink() {
        Item seed = getSeedJob();
        if (seed == null) {
            return null;
        }
        StaplerRequest2 request = Stapler.getCurrentRequest2();
        return (request != null ? request.getContextPath() : "") + "/" + seed.getUrl();
    }

    @Extension
    public static final class Factory extends AnnotationFactory<Job> {
        @Override
        public Class<Job> type() {
            return Job.class;
        }

        @NonNull
        @Override
        public List<? extends Annotation> createFor(@NonNull Job target) {
            SeedJobAction seed = target.getAction(SeedJobAction.class);
            if (seed == null || !seed.isConfigChanged()) {
                return List.of();
            }
            return List.of(new ConfigChangedAnnotation(target, seed.getSeedJob()));
        }
    }
}
