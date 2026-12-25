package tools.dynamia.app.controllers;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.DependsOn;
import org.springframework.http.HttpStatus;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.dynamia.commons.ObjectOperations;
import tools.dynamia.commons.StringUtils;
import tools.dynamia.crud.CrudPage;
import tools.dynamia.integration.Containers;
import tools.dynamia.navigation.ModuleContainer;
import tools.dynamia.navigation.NavigationRestrictions;
import tools.dynamia.navigation.Page;
import tools.dynamia.viewers.Field;
import tools.dynamia.viewers.ViewDescriptor;
import tools.dynamia.viewers.ViewDescriptorFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Providers of the `providerpickerbox` and `providermultipickerbox` fields, for REST clients.
 * <p>
 * GET /apps/api/metadata/providers?type={className}&field={field}
 * <p>
 * The type is never loaded from the request: it must be the `params.className` that a view descriptor declares for that
 * field, of the entity of a `CrudPage` the current user can access. The class, and the properties read as id, name and
 * icon (`idField`, `nameField`, `iconField`), come from that descriptor. Anything else is a 404.
 */
@RestController
@RequestMapping(value = ApplicationMetadataController.PATH + "/providers", produces = "application/json")
@Tag(name = "DynamiaApplicationMetadata")
@DependsOn({"applicationInfo"})
public class ProvidersController {

    private static final Set<String> PICKERS = Set.of("providerpickerbox", "providermultipickerbox");

    private final ViewDescriptorFactory viewDescriptorFactory;
    private final ModuleContainer moduleContainer;

    public ProvidersController(ViewDescriptorFactory viewDescriptorFactory, ModuleContainer moduleContainer) {
        this.viewDescriptorFactory = viewDescriptorFactory;
        this.moduleContainer = moduleContainer;
    }

    /**
     * A provider as a picker shows it.
     *
     * @param id   value the field stores
     * @param name text to show
     * @param icon icon css class, or null
     */
    public record ProviderOption(String id, String name, String icon) {
    }

    /**
     * @param type  the `className` declared by the field
     * @param field name of the field in the descriptor
     * @return the providers of that type, sorted by name
     * @throws ResponseStatusException 404 if no accessible page declares that type for that field
     */
    @GetMapping(value = "", produces = "application/json")
    public List<ProviderOption> getProviders(@RequestParam("type") String type, @RequestParam("field") String field) {
        var declared = findDeclaration(type, field)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Providers not found"));
        Class<?> providerClass = providerClass(String.valueOf(declared.getParams().get("className")));

        var options = new ArrayList<ProviderOption>();
        for (Object provider : Containers.get().findObjects(providerClass)) {
            String id = read(provider, declared, "idField", "id");
            if (id != null) {
                String name = read(provider, declared, "nameField", "name");
                options.add(new ProviderOption(id, StringUtils.capitalize(name != null ? name : id),
                        read(provider, declared, "iconField", "icon")));
            }
        }
        options.sort(Comparator.comparing(ProviderOption::name, String.CASE_INSENSITIVE_ORDER));
        return options;
    }

    /** The class a descriptor names, resolved like the ZK picker does (names with `_` or `$` included). */
    private static Class<?> providerClass(String declaredName) {
        try {
            return ClassUtils.forName(declaredName, null);
        } catch (ClassNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Providers not found", e);
        }
    }

    private Optional<Field> findDeclaration(String type, String field) {
        var pages = new ArrayList<Page>();
        moduleContainer.getModules().forEach(module -> module.forEachPage(pages::add));
        return pages.stream()
                .filter(page -> page instanceof CrudPage && NavigationRestrictions.allowAccess(page))
                .map(page -> ((CrudPage) page).getEntityClass())
                .filter(Objects::nonNull)
                .distinct()
                .map(viewDescriptorFactory::findDescriptorByClass)
                .filter(Objects::nonNull)
                .flatMap(Set::stream)
                .map(ViewDescriptor::getFields)
                .flatMap(List::stream)
                .filter(f -> field.equals(f.getName()) && isPicker(f) && type.equals(f.getParams().get("className")))
                .findFirst();
    }

    private static boolean isPicker(Field field) {
        return field.getComponent() != null && PICKERS.contains(field.getComponent().toLowerCase());
    }

    private static String read(Object provider, Field field, String param, String defaultProperty) {
        Object property = field.getParams().get(param);
        try {
            Object value = ObjectOperations.invokeGetMethod(provider, property != null ? property.toString() : defaultProperty);
            return value != null ? value.toString() : null;
        } catch (Exception e) {
            // the provider has no such property
            return null;
        }
    }
}
