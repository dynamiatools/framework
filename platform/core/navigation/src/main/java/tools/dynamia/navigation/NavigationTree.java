package tools.dynamia.navigation;

import tools.dynamia.commons.logger.LoggingService;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

public class NavigationTree implements Serializable {

    private List<NavigationNode> navigation;

    public NavigationTree() {
    }

    public NavigationTree(List<NavigationNode> nodes) {
        this.navigation = nodes;
    }

    public void addNode(NavigationNode node) {
        if (navigation == null) {
            navigation = new ArrayList<>();
        }
        navigation.add(node);
    }

    public List<NavigationNode> getNavigation() {
        return navigation;
    }

    public void setNavigation(List<NavigationNode> nodes) {
        this.navigation = nodes;
    }

    public void forEachNode(Consumer<NavigationNode> action) {
        if (navigation != null) {
            traverse(action, navigation);
        }
    }

    private void traverse(Consumer<NavigationNode> action, List<NavigationNode> nodes) {
        if (navigation != null) {
            for (NavigationNode node : nodes) {
                action.accept(node);
                if (node.getChildren() != null) {
                    traverse(action, node.getChildren());
                }
            }
        }
    }

    /**
     * Build default navigation tree
     *
     * @return navigation tree
     */
    public static NavigationTree buildDefault() {

        try {
            var labelProviders = NavigationLabels.providers();
            var builder = new DefaultNavigationBuilder() {
                @Override
                public void buildNavigation() {
                    setViewBuilder(defaultViewVuilder());
                    List<Module> modules = new ArrayList<>(ModuleContainer.getInstance().getModules());
                    modules.sort(new ModuleComparator());
                    for (Module module : modules) {
                        // an invisible module is hidden whatever the restrictions answer (a restriction that grants access
                        // would otherwise win over NoVisibleRestriction, which runs last)
                        if (module.isVisible() && NavigationRestrictions.allowAccess(module) && hasPagesWithAccess(module)) {
                            var moduleNode = new NavigationNode(module, labelProviders);
                            getNavigationTree().addNode(moduleNode);
                            buildPages(module.getDefaultPageGroup(), moduleNode);
                            buildPageGroups(module, moduleNode);
                        }
                    }
                }

                @Override
                protected void buildPages(PageGroup pageGroup, NavigationNode parentNode) {
                    var pages = new ArrayList<>(pageGroup.getPages());
                    for (Page p : pages) {
                        if (NavigationRestrictions.allowAccess(p) && p.isVisible()) {
                            var pageNode = new NavigationNode(p, labelProviders);
                            parentNode.addChild(pageNode);
                        }
                    }
                }
            };
            builder.buildNavigation();
            return builder.getNavigationTree();
        } catch (Exception e) {
            return new NavigationTree(List.of(new NavigationNode("error", "Invalid Navigation Tree", null)));
        }
    }

    /**
     * Finds one page of the tree {@link #buildDefault()} would build, checking access only for that page and its
     * ancestors instead of for every page of the application. The result is the first page, in tree order, that the
     * matcher accepts and the current user can see: the page, its groups and its module are visible and allowed.
     *
     * @param matcher cheap test of the wanted page, run before any access check
     * @param mayContain given the virtual path of a module or page group, false if the wanted page cannot be inside it
     * @return the page, or {@code null} if the tree would not have it
     */
    public static Page findDefaultPage(Predicate<Page> matcher, Predicate<String> mayContain) {
        try {
            var builder = new DefaultNavigationBuilder();
            List<Module> modules = new ArrayList<>(ModuleContainer.getInstance().getModules());
            modules.sort(new ModuleComparator());
            for (Module module : modules) {
                if (module.isVisible() && mayContain.test(module.getVirtualPath())) {
                    Predicate<Page> visible = page -> matcher.test(page)
                            && NavigationRestrictions.allowAccess(module) && builder.hasPagesWithAccess(module)
                            && NavigationRestrictions.allowAccess(page) && page.isVisible();
                    Page found = findPage(module.getDefaultPageGroup(), visible);
                    for (PageGroup group : module.getPageGroups()) {
                        if (found != null) {
                            break;
                        }
                        found = findInGroup(group, visible, mayContain);
                    }
                    if (found != null) {
                        return found;
                    }
                }
            }
        } catch (Exception e) {
            // as buildDefault(): navigation that cannot be built gives no page
            LoggingService.get(NavigationTree.class).warn("Cannot look up a navigation page: " + e.getMessage());
        }
        return null;
    }

    private static Page findInGroup(PageGroup group, Predicate<Page> matcher, Predicate<String> mayContain) {
        // the access check comes before getPages(): a dynamic group may be expensive to list
        if (!mayContain.test(group.getVirtualPath()) || !NavigationRestrictions.allowAccess(group) || !group.isVisible()) {
            return null;
        }
        for (PageGroup subgroup : group.getPageGroups()) {
            Page found = findInGroup(subgroup, matcher, mayContain);
            if (found != null) {
                return found;
            }
        }
        return findPage(group, matcher);
    }

    private static Page findPage(PageGroup group, Predicate<Page> matcher) {
        for (Page page : group.getPages()) {
            if (matcher.test(page)) {
                return page;
            }
        }
        return null;
    }

}
