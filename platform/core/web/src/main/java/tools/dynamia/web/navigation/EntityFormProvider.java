package tools.dynamia.web.navigation;

/**
 * A form over a single record that is not a CRUD page: the settings of a module, for example. The bean that implements it
 * says which page it is, so the access rules of that page apply, and keeps the loading and saving rules in one place for
 * every user interface.
 *
 * <p>The record is read and written with its {@code form} view: what that view does not list cannot be written.</p>
 */
public interface EntityFormProvider<T> {

    /**
     * Virtual path of the navigation page this form belongs to.
     */
    String getPagePath();

    Class<T> getEntityClass();

    /**
     * The record of the current user.
     */
    T load();

    /**
     * Validates and saves the record.
     *
     * @throws tools.dynamia.domain.ValidationError if the record is not valid
     */
    void save(T entity);
}
