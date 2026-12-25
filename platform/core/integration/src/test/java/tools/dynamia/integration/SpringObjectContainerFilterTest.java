package tools.dynamia.integration;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpringObjectContainerFilterTest {

    public static class Wanted implements Runnable {
        public void run() {
        }
    }

    public static class Unbuildable implements Runnable {
        public Unbuildable() {
            throw new IllegalStateException("only exists inside a UI context");
        }

        public void run() {
        }
    }

    @Test
    void rejectedClassesAreNeverCreated() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean("wanted", Wanted.class);
            context.registerBean("unbuildable", Unbuildable.class, bd -> bd.setLazyInit(true));
            context.refresh();
            var container = new SpringObjectContainer();
            container.setApplicationContext(context);
            try {
                List<Runnable> found = container.getObjects(Runnable.class, type -> type == Wanted.class);

                assertEquals(1, found.size());
            } finally {
                Containers.get().removeAllContainers();
            }
        }
    }
}
