package org.example.io;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BinarySerializerFilterTest {

    private static final int LINE_STEP = 40;

    @Test
    void rejectsForeignClassInBinaryFile() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(buffer)) {
            out.writeInt(3);
            out.writeObject(new String[]{"подмена"});
        }
        Path file = Files.createTempFile("foreign", ".ctb");
        Files.write(file, pack(buffer.toByteArray()));
        try {
            SerializationException error = assertThrows(SerializationException.class,
                    () -> new BinarySerializer().load(file));
            assertTrue(error.getMessage().contains("повреждён"));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void stillLoadsValidFixture() throws Exception {
        var file = Path.of("src/test/resources/fixtures/valid.ctb");
        var contacts = new BinarySerializer().load(file);
        assertTrue(contacts.length > 0);
    }

    private static byte[] pack(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < data.length; i++) {
            out.write(data[i] ^ (i * 73 + 0x5A));
            if ((i + 1) % LINE_STEP == 0) {
                out.write('\n');
            }
        }
        return out.toByteArray();
    }
}
