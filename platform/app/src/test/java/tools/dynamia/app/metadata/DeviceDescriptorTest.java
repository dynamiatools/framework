package tools.dynamia.app.metadata;

import org.junit.jupiter.api.Test;
import tools.dynamia.viewers.impl.DefaultViewDescriptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A view declared once per device (a tree and its mobile tree) is answered by device, not by load order. */
class DeviceDescriptorTest {

    static class Concept {
    }

    private static ViewDescriptorMetadata descriptor(String view, String device) {
        var descriptor = new DefaultViewDescriptor(Concept.class, view, false);
        descriptor.setDevice(device);
        descriptor.setId(view + "-" + device);
        return new ViewDescriptorMetadata(descriptor);
    }

    private static List<String> idsFor(String device, ViewDescriptorMetadata... descriptors) {
        var metadata = new EntityMetadata(Concept.class);
        metadata.setDescriptors(List.of(descriptors));
        return metadata.descriptorsFor(device).stream().map(ViewDescriptorMetadata::getId).toList();
    }

    @Test
    void screenUnlessADeviceIsAskedFor() {
        var mobile = descriptor("tree", "smartphone");
        var screen = descriptor("tree", "screen");
        var form = descriptor("form", "screen");

        assertEquals(List.of("tree-screen", "form-screen"), idsFor(null, mobile, screen, form));
        assertEquals(List.of("tree-screen", "form-screen"), idsFor(null, screen, mobile, form));
        assertEquals(List.of("tree-smartphone", "form-screen"), idsFor("smartphone", screen, mobile, form));
        assertEquals(List.of("tree-screen"), idsFor("tablet", mobile, screen));
    }

    @Test
    void aViewOnlyADeviceDeclaresIsStillThere() {
        assertEquals(List.of("table-smartphone"), idsFor(null, descriptor("table", "smartphone")));
    }
}
