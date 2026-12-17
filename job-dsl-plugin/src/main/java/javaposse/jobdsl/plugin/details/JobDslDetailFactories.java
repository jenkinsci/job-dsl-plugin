package javaposse.jobdsl.plugin.details;

import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.Run;
import hudson.model.View;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.StreamSupport;
import javaposse.jobdsl.dsl.GeneratedConfigFile;
import javaposse.jobdsl.dsl.GeneratedUserContent;
import javaposse.jobdsl.plugin.Messages;
import javaposse.jobdsl.plugin.actions.GeneratedConfigFilesAction;
import javaposse.jobdsl.plugin.actions.GeneratedConfigFilesBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedJobsAction;
import javaposse.jobdsl.plugin.actions.GeneratedJobsBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedUserContentsAction;
import javaposse.jobdsl.plugin.actions.GeneratedUserContentsBuildAction;
import javaposse.jobdsl.plugin.actions.GeneratedViewsAction;
import javaposse.jobdsl.plugin.actions.GeneratedViewsBuildAction;
import javaposse.jobdsl.plugin.actions.SeedJobAction;
import jenkins.model.details.Detail;
import jenkins.model.details.DetailFactory;
import jenkins.model.details.LinkDetail;
import jenkins.model.details.RelatedItem;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/**
 * Shows what a seed job and its builds generated, and the seed job of a generated job, as details on the new job and
 * build pages.
 */
@Restricted(NoExternalUse.class)
public final class JobDslDetailFactories {

    static final String ICON = "symbol-directory plugin-job-dsl";

    private JobDslDetailFactories() {}

    @Extension
    public static final class JobDetails extends DetailFactory<Job> {
        @Override
        public Class<Job> type() {
            return Job.class;
        }

        @NonNull
        @Override
        public List<? extends Detail> createFor(@NonNull Job target) {
            List<Detail> details = new ArrayList<>();
            SeedJobAction seed = target.getAction(SeedJobAction.class);
            if (seed != null) {
                Item seedJob = seed.getSeedJob();
                if (seedJob != null && seedJob.hasPermission(Item.READ)) {
                    details.add(new LinkDetail(
                            target,
                            ICON,
                            Messages.SeedJobDetail_SeedJob(seedJob.getFullDisplayName()),
                            "/" + seedJob.getUrl()));
                }
                Item templateJob = seed.getTemplateJob();
                if (templateJob != null && templateJob.hasPermission(Item.READ)) {
                    details.add(new LinkDetail(
                            target,
                            ICON,
                            Messages.SeedJobDetail_TemplateJob(templateJob.getFullDisplayName()),
                            "/" + templateJob.getUrl()));
                }
                if (seed.isConfigChanged()) {
                    details.add(new ConfigChangedDetail(target));
                }
            }
            GeneratedJobsAction jobs = target.getAction(GeneratedJobsAction.class);
            if (jobs != null) {
                details.add(items(target, jobs.getItems()));
            }
            GeneratedViewsAction views = target.getAction(GeneratedViewsAction.class);
            if (views != null) {
                details.add(views(target, views.getViews()));
            }
            GeneratedConfigFilesAction configFiles = target.getAction(GeneratedConfigFilesAction.class);
            if (configFiles != null) {
                details.add(configFiles(target, configFiles.findAllGeneratedObjects()));
            }
            GeneratedUserContentsAction userContents = target.getAction(GeneratedUserContentsAction.class);
            if (userContents != null) {
                details.add(userContents(target, userContents.findAllGeneratedObjects()));
            }
            return details;
        }
    }

    @Extension
    public static final class RunDetails extends DetailFactory<Run> {
        @Override
        public Class<Run> type() {
            return Run.class;
        }

        @NonNull
        @Override
        public List<? extends Detail> createFor(@NonNull Run target) {
            List<Detail> details = new ArrayList<>();
            GeneratedJobsBuildAction jobs = target.getAction(GeneratedJobsBuildAction.class);
            if (jobs != null) {
                details.add(items(target, jobs.getItems()));
            }
            GeneratedViewsBuildAction views = target.getAction(GeneratedViewsBuildAction.class);
            if (views != null) {
                details.add(views(target, views.getViews()));
            }
            GeneratedConfigFilesBuildAction configFiles = target.getAction(GeneratedConfigFilesBuildAction.class);
            if (configFiles != null && configFiles.getModifiedObjects() != null) {
                details.add(configFiles(target, configFiles.getModifiedObjects()));
            }
            GeneratedUserContentsBuildAction userContents = target.getAction(GeneratedUserContentsBuildAction.class);
            if (userContents != null && userContents.getModifiedObjects() != null) {
                details.add(userContents(target, userContents.getModifiedObjects()));
            }
            return details;
        }
    }

    private static Detail items(hudson.model.Actionable target, Iterable<Item> items) {
        return new GeneratedObjectsDetail(
                target,
                () -> StreamSupport.stream(items.spliterator(), false)
                        .filter(item -> item.hasPermission(Item.READ))
                        .map(RelatedItem::of)
                        .toList(),
                size -> size == 1
                        ? Messages.GeneratedObjectsDetail_Items_One()
                        : Messages.GeneratedObjectsDetail_Items_Many(size));
    }

    private static Detail views(hudson.model.Actionable target, Iterable<View> views) {
        return new GeneratedObjectsDetail(
                target,
                () -> StreamSupport.stream(views.spliterator(), false)
                        .filter(view -> view.hasPermission(View.READ))
                        .map(view -> new RelatedItem(fullDisplayName(view), view.getUrl(), "symbol-view"))
                        .toList(),
                size -> size == 1
                        ? Messages.GeneratedObjectsDetail_Views_One()
                        : Messages.GeneratedObjectsDetail_Views_Many(size));
    }

    private static String fullDisplayName(View view) {
        String owner = view.getOwner().getItemGroup().getFullDisplayName();
        return owner.isEmpty() ? view.getDisplayName() : owner + " » " + view.getDisplayName();
    }

    private static Detail configFiles(hudson.model.Actionable target, Collection<GeneratedConfigFile> configFiles) {
        return new GeneratedObjectsDetail(
                target,
                () -> configFiles.stream()
                        .map(file -> new RelatedItem(
                                file.getName(), "configfiles/editConfig?id=" + file.getId(), "symbol-document-text"))
                        .toList(),
                size -> size == 1
                        ? Messages.GeneratedObjectsDetail_ConfigFiles_One()
                        : Messages.GeneratedObjectsDetail_ConfigFiles_Many(size));
    }

    private static Detail userContents(hudson.model.Actionable target, Collection<GeneratedUserContent> userContents) {
        return new GeneratedObjectsDetail(
                target,
                () -> userContents.stream()
                        .map(content -> new RelatedItem(
                                content.getPath(), "userContent/" + content.getPath(), "symbol-document-text"))
                        .toList(),
                size -> size == 1
                        ? Messages.GeneratedObjectsDetail_UserContents_One()
                        : Messages.GeneratedObjectsDetail_UserContents_Many(size));
    }
}
