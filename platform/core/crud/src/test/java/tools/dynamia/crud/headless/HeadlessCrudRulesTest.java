package tools.dynamia.crud.headless;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.dynamia.domain.InMemoryCrudService;
import tools.dynamia.domain.ValidationError;
import tools.dynamia.integration.Containers;
import tools.dynamia.integration.SimpleObjectContainer;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HeadlessCrudRulesTest {

    private static class Data extends InMemoryCrudService {
        final List<String> writes = new ArrayList<>();

        @Override
        @SuppressWarnings("unchecked")
        public <T> T find(Class<T> type, Serializable id) {
            return (T) getEntities(Note.class).stream().map(Note.class::cast)
                    .filter(n -> n.getId().equals(id)).findFirst().orElse(null);
        }

        @Override
        public <T> T save(T t, Serializable id) {
            writes.add("save");
            return t;
        }

        @Override
        public void delete(Class type, Serializable id) {
            writes.add("delete:" + id);
        }
    }

    private final Data data = new Data();
    private final RecordingRules rules = new RecordingRules();
    private final Note mine = new Note(1, "mine");
    private final Note other = new Note(2, "other");

    @BeforeEach
    void setUp() {
        Containers.get().removeAllContainers();
        data.getEntities(Note.class).addAll(List.of(mine, other));
        var container = new SimpleObjectContainer();
        container.addObject("rules", rules);
        Containers.get().installObjectContainer(container);
    }

    @AfterEach
    void tearDown() {
        Containers.get().removeAllContainers();
    }

    private HeadlessCrudController<Note> controller() {
        return new HeadlessCrudController<>(Note.class, data);
    }

    @Test
    void savingChecksTheStoredRecordOnceAndRunsTheSaveHooks() {
        var controller = controller();
        controller.setEntity(mine);

        controller.save();

        assertEquals(List.of("checkEdit:mine", "beforeSave:mine", "afterSave"), rules.calls);
        assertEquals(List.of("save"), data.writes);
    }

    @Test
    void anAlreadyCheckedRecordIsNotCheckedAgain() {
        var controller = controller();
        controller.checkEdit(mine);
        controller.setEntity(mine);

        controller.save();

        assertEquals(List.of("checkEdit:mine", "beforeSave:mine", "afterSave"), rules.calls);
    }

    @Test
    void aRefusedSaveWritesNothing() {
        rules.refused.add("beforeSave");
        var controller = controller();
        controller.setEntity(new Note());

        assertThrows(ValidationError.class, controller::doSave);
        assertEquals(List.of(), data.writes);
    }

    @Test
    void oneRefusedRecordStopsTheWholeBulkDelete() {
        var picky = new RecordingRules() {
            @Override
            public void checkDelete(Note note) {
                if (note.getId() == 2) {
                    throw new ValidationError("Locked");
                }
            }
        };
        var container = new SimpleObjectContainer();
        container.addObject("picky", picky);
        Containers.get().removeAllContainers();
        Containers.get().installObjectContainer(container);
        var controller = controller();
        controller.setSelected(mine);
        controller.setSelection(List.of(mine, other));

        assertThrows(ValidationError.class, controller::delete);
        assertThrows(ValidationError.class, controller::doDelete);
        assertEquals(List.of(), data.writes);
    }

    @Test
    void recordsOutOfTheQueryRulesAreNotFoundById() {
        assertSame(mine, HeadlessRecords.UNRESTRICTED.find(Note.class, 1L, data));
        assertNull(HeadlessRecords.UNRESTRICTED.find(Note.class, 2L, data));
    }
}
