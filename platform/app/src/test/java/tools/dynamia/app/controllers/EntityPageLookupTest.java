package tools.dynamia.app.controllers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.dynamia.app.metadata.ApplicationMetadataEntities;
import tools.dynamia.app.metadata.ApplicationMetadataLoader;
import tools.dynamia.app.metadata.EntityMetadata;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;
import tools.dynamia.navigation.Module;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.NavigationElement;
import tools.dynamia.navigation.NavigationRestriction;
import tools.dynamia.navigation.NavigationTree;
import tools.dynamia.navigation.Page;
import tools.dynamia.navigation.PageGroup;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The entity of a CrudPage is resolved without building the whole navigation tree, and only when that tree would
 * show the page to the user.
 */
class EntityPageLookupTest {

    private final Set<NavigationElement> denied = new HashSet<>();
    private final Set<NavigationElement> asked = new HashSet<>();
    private Module module;
    private PageGroup group;
    private PageGroup subgroup;
    private CrudPage books;
    private CrudPage authors;
    private ApplicationMetadataController controller;

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        var container = new SimpleObjectContainer();
        var modules = new ModuleContainer();
        container.addObject("modules", modules);
        container.addObject("restriction", new NavigationRestriction() {
            @Override
            public Boolean allowAccess(NavigationElement element) {
                asked.add(element);
                return denied.contains(element) ? false : null;
            }

            @Override
            public int getOrder() {
                return 0;
            }
        });
        Containers.get().installObjectContainer(container);

        module = new Module("library", "Library");
        books = new CrudPage("books", "Books", LookupBook.class);
        module.addPage(books);
        group = new PageGroup("people", "People");
        subgroup = new PageGroup("writers", "Writers");
        authors = new CrudPage("authors", "Authors", LookupAuthor.class);
        subgroup.addPage(authors);
        group.addPageGroup(subgroup);
        module.addPageGroup(group);
        modules.installModule(module);

        controller = new ApplicationMetadataController(new ApplicationMetadataLoader(null, null) {
            @Override
            public ApplicationMetadataEntities loadEntities() {
                return new ApplicationMetadataEntities(new ArrayList<>());
            }

            @Override
            public EntityMetadata loadEntityMetadata(Class entityClass) {
                var metadata = new EntityMetadata(entityClass);
                metadata.setActions(List.of());
                metadata.setDescriptors(List.of());
                return metadata;
            }
        }, null);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private String byPath(Page page) {
        return controller.getEntityMetadataByPath(page.getVirtualPath()).getName();
    }

    /** What the previous implementation saw: whether the navigation tree has the page. */
    private boolean inTree(Page page) {
        var found = new boolean[1];
        NavigationTree.buildDefault().forEachNode(node -> found[0] |= node.getElement() == page);
        return found[0];
    }

    private void assertHidden(Page page, String entityId) {
        assertFalse(inTree(page));
        assertEquals("Unknown Entity", byPath(page));
        assertEquals("Unknown Entity", controller.getEntityMetadata(entityId).getName());
    }

    @Test
    void resolvesAVisiblePageByPathAndById() {
        assertEquals("LookupBook", byPath(books));
        assertEquals("LookupAuthor", byPath(authors));
        assertEquals("LookupAuthor", controller.getEntityMetadata("LookupAuthor").getName());
    }

    @Test
    void onlyAsksForThePageAndItsAncestors() {
        byPath(books);

        assertFalse(asked.contains(authors));
        assertFalse(asked.contains(group));
    }

    @Test
    void unknownPathGivesUnknownEntity() {
        assertEquals("Unknown Entity", controller.getEntityMetadataByPath("library/nothing").getName());
    }

    @Test
    void invisiblePageIsUnknown() {
        books.setVisible(false);
        assertHidden(books, "LookupBook");
    }

    @Test
    void deniedPageIsUnknown() {
        denied.add(books);
        assertHidden(books, "LookupBook");
    }

    @Test
    void invisibleModuleIsUnknown() {
        module.setVisible(false);
        assertHidden(books, "LookupBook");
    }

    @Test
    void deniedModuleIsUnknown() {
        denied.add(module);
        assertHidden(books, "LookupBook");
    }

    @Test
    void invisibleGroupHidesThePagesOfItsSubgroups() {
        group.setVisible(false);
        assertHidden(authors, "LookupAuthor");
    }

    @Test
    void deniedGroupOrSubgroupIsUnknown() {
        denied.add(subgroup);
        assertHidden(authors, "LookupAuthor");
    }

    @Test
    void moduleWithoutAnyAllowedFirstLevelPageHidesItsSubgroupPages() {
        denied.add(books);
        assertHidden(authors, "LookupAuthor");
    }
}

// top level: ObjectOperations.findClass does not take nested class names
class LookupBook {
}

class LookupAuthor {
}
