package tools.dynamia.app.metadata;

import org.springframework.context.annotation.DependsOn;
import tools.dynamia.actions.Action;
import tools.dynamia.actions.ActionComparator;
import tools.dynamia.actions.ActionLoader;
import tools.dynamia.actions.ActionRuntime;
import tools.dynamia.actions.ActionRuntimes;
import tools.dynamia.actions.RemoteAction;
import tools.dynamia.actions.ApplicationGlobalAction;
import tools.dynamia.actions.ApplicationGlobalRemoteAction;
import tools.dynamia.app.ApplicationInfo;
import tools.dynamia.app.controllers.ApplicationMetadataController;
import tools.dynamia.commons.ApplicableClass;
import tools.dynamia.crud.CrudAction;
import tools.dynamia.crud.CrudRemoteAction;
import tools.dynamia.crud.headless.HeadlessCrudRemoteAction;
import tools.dynamia.integration.sterotypes.Service;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;

import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Loader and factory for application metadata objects.
 * <p>
 * This service provides methods to load metadata for the application, entities, and global actions.
 * It uses {@link ApplicationInfo} and {@link ViewDescriptorFactory} to gather and construct metadata objects for API and UI clients.
 * <p>
 * Typical usage is in controllers or service layers that need to expose metadata endpoints.
 *
 * @author Mario A. Serrano Leones
 * @since 2023
 */
@Service
@DependsOn({"applicationInfo"})
public class ApplicationMetadataLoader {

    /**
     * Application information source.
     */
    private final ApplicationInfo applicationInfo;
    /**
     * Factory for view descriptors, used to discover entity views.
     */
    private final ViewDescriptorFactory viewDescriptorFactory;


    /**
     * Constructs a new {@code ApplicationMetadataLoader} with the given application info and view descriptor factory.
     *
     * @param applicationInfo the application information source
     * @param viewDescriptorFactory the factory for view descriptors
     */
    public ApplicationMetadataLoader( ApplicationInfo applicationInfo, ViewDescriptorFactory viewDescriptorFactory) {
        this.applicationInfo = applicationInfo;
        this.viewDescriptorFactory = viewDescriptorFactory;
    }


    /**
     * Loads the metadata for the application.
     *
     * @return the {@link ApplicationMetadata} object
     */
    public ApplicationMetadata load() {
        return new ApplicationMetadata(applicationInfo);
    }

    /**
     * Loads the metadata for all entities in the application.
     *
     * @return the {@link ApplicationMetadataEntities} object containing all entity metadata
     */
    public ApplicationMetadataEntities loadEntities() {
        ApplicationMetadataEntities metadata = new ApplicationMetadataEntities();
        metadata.setEntities(new ArrayList<>());
        viewDescriptorFactory.findDescriptorsByType("form")
                .forEach(d -> {
                    var entityClass = d.getKey();
                    var entity = loadEntityMetadata(entityClass);
                    metadata.getEntities().add(entity);
                });
        validateUniqueEntityIds(metadata.getEntities());
        return metadata;
    }

    /**
     * Fails fast if two entities resolve to the same {@link EntityMetadata#getId()} (the class's
     * simple name). The {@code /apps/api/metadata/entities/{id}} contract requires that id to be
     * unique across the application — see {@code docs/design} note on entity metadata identifiers
     * for why the fully qualified class name is no longer used as the wire identifier.
     *
     * @param entities the loaded entity metadata list
     * @throws IllegalStateException if a duplicate id is found, naming the colliding classes
     */
    private void validateUniqueEntityIds(List<EntityMetadata> entities) {
        var duplicates = entities.stream()
                .collect(Collectors.groupingBy(EntityMetadata::getId))
                .entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> e.getKey() + " -> " + e.getValue().stream().map(EntityMetadata::getClassName).toList())
                .collect(Collectors.joining("; "));
        if (!duplicates.isEmpty()) {
            throw new IllegalStateException("Duplicate entity simple class names found while building " +
                    "application metadata: " + duplicates + ". /apps/api/metadata/entities/{id} requires each " +
                    "entity's simple class name to be unique; rename one of the colliding classes.");
        }
    }

    /**
     * Loads the metadata for all global actions in the application.
     *
     * @return the {@link ApplicationMetadataActions} object containing all global action metadata
     */
    public ApplicationMetadataActions loadGlobalActions() {
        ApplicationMetadataActions metadata = new ApplicationMetadataActions();
        metadata.setActions(new ArrayList<>());
        ActionLoader<ApplicationGlobalRemoteAction> actionLoader = new ActionLoader<>(ApplicationGlobalRemoteAction.class);
        actionLoader.load().forEach(action -> {
            var actionMetadata = new ActionMetadata(action);
            metadata.getActions().add(actionMetadata);
        });

        return metadata;

    }

    public EntityMetadata loadEntityMetadata(Class entityClass) {
        var entity = new EntityMetadata(entityClass);

        Set<ViewDescriptor> descriptors = viewDescriptorFactory.findDescriptorByClass(entityClass);
        if(descriptors==null || descriptors.isEmpty()) {
            descriptors = new HashSet<>();
            descriptors.add(viewDescriptorFactory.getDescriptor(entityClass, "form"));
            descriptors.add(viewDescriptorFactory.getDescriptor(entityClass, "table"));
            descriptors.add(viewDescriptorFactory.getDescriptor(entityClass, "crud"));
        }
        // the factory keeps them in a set: screen first, and of those the one it would answer with, so no client depends
        // on the load order
        entity.setDescriptors(descriptors.stream()
                .sorted(Comparator.comparing((ViewDescriptor d) -> !"screen".equals(d.getDevice()))
                        .thenComparing(d -> viewDescriptorFactory.findDescriptor(entityClass, d.getDevice(), d.getViewTypeName()) != d)
                        .thenComparing(d -> d.getViewTypeName() + " " + d.getDevice() + " " + d.getId()))
                .map(ViewDescriptorMetadata::new).toList());

        // every action: this metadata is cached for all users, and whoever serves it filters by restrictions
        List<Action> actions = loadEntityActions(entityClass, true);

        entity.setActions(actions
                .stream().map(a -> {
                    var md = new ActionMetadata(a);
                    if (a instanceof RemoteAction) {
                        md.setEndpoint(ApplicationMetadataController.PATH + "/entities/" + entity.getId() + "/actions/" + a.getId());
                    }
                    return md;
                })
                .toList());

        loadEnpoint(entity);
        return entity;
    }

    /**
     * Loads the actions of an entity, as fresh as the container gives them.
     *
     * @param entityClass        the entity class
     * @param ignoreRestrictions true to include the actions the {@code ActionRestriction}s deny, for a caller that checks
     *                           them itself
     * @return the remote actions of the class, plus its local {@code HEADLESS} actions wrapped as
     * {@link HeadlessCrudRemoteAction} and its {@code FRONTEND} ones, sorted by position
     */
    public List<Action> loadEntityActions(Class entityClass, boolean ignoreRestrictions) {
        ActionLoader<CrudRemoteAction> loader = new ActionLoader<>(CrudRemoteAction.class);
        loader.setIgnoreRestrictions(ignoreRestrictions);
        List<Action> actions = new ArrayList<>(loader.load(action -> isApplicable(entityClass, action)));

        // Local actions, by what each concrete class declares: HEADLESS ones are served by replay and replace a hand
        // written remote action with the same id; FRONTEND ones are published without endpoint; the rest are not published
        // Filtered by class first: ZK actions cannot be instantiated in a REST request
        var localLoader = new ActionLoader<>(CrudAction.class);
        localLoader.setIgnoreRestrictions(ignoreRestrictions);
        var locals = localLoader
                .loadByClass(type -> ActionRuntimes.of(type, null) == ActionRuntime.HEADLESS
                        || ActionRuntimes.of(type, null) == ActionRuntime.FRONTEND)
                .stream()
                .filter(action -> ApplicableClass.isApplicable(entityClass, action.getApplicableClasses(), true))
                .toList();
        var headless = locals.stream()
                .filter(action -> ActionRuntimes.of(action) == ActionRuntime.HEADLESS)
                .<Action>map(HeadlessCrudRemoteAction::new).toList();
        var frontend = locals.stream()
                .filter(action -> ActionRuntimes.of(action) == ActionRuntime.FRONTEND)
                .<Action>map(action -> action).toList();
        var publishedIds = headless.stream().map(Action::getId).collect(Collectors.toSet());
        actions.removeIf(a -> publishedIds.contains(a.getId()));
        actions.addAll(headless);
        actions.addAll(frontend);
        actions.sort(new ActionComparator());
        return actions;
    }

    private boolean isApplicable(final Class targetClass, CrudRemoteAction crudAction) {
        return ApplicableClass.isApplicable(targetClass, crudAction.getApplicableClasses(), true);
    }

    private void loadEnpoint(EntityMetadata entity) {
        // Was "/entity/" + className (singular path segment, wrong mapping, and leaked the FQCN) —
        // aligned with the constructor's own "/entities/{id}" endpoint and the id-based contract.
        entity.setEndpoint(ApplicationMetadataController.PATH + "/entities/" + entity.getId());
    }
}
