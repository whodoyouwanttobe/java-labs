package org.example.io;

import org.example.model.Contact;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamException;
import java.nio.file.Files;
import java.nio.file.Path;

public class BinarySerializer implements Serializer {

    private static final int LINE_STEP = 40;

    @Override
    public String getFormat() {
        return "ctb";
    }

    @Override
    public void save(Contact[] contacts, Path file) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(buffer)) {
            out.writeInt(SCHEMA_VERSION);
            out.writeObject(contacts);
        }
        Files.write(file, pack(buffer.toByteArray()));
    }

    @Override
    public Contact[] load(Path file) throws IOException, SerializationException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(unpack(Files.readAllBytes(file))))) {
            int version = in.readInt();
            if (version != SCHEMA_VERSION) {
                throw new SerializationException(
                        "Версия файла " + version + " не поддерживается, нужна " + SCHEMA_VERSION);
            }
            return (Contact[]) in.readObject();
        } catch (EOFException e) {
            throw new SerializationException("файл пустой или обрывается раньше времени");
        } catch (ObjectStreamException | ClassNotFoundException | ClassCastException e) {
            throw new SerializationException("файл повреждён или это не файл справочника");
        }
    }

    private byte[] pack(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < data.length; i++) {
            out.write(data[i] ^ (i * 73 + 0x5A));
            if ((i + 1) % LINE_STEP == 0) {
                out.write('\n');
            }
        }
        return out.toByteArray();
    }

    private byte[] unpack(byte[] bytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < bytes.length; i++) {
            if (i % (LINE_STEP + 1) == LINE_STEP) {
                continue;
            }
            int k = out.size();
            out.write(bytes[i] ^ (k * 73 + 0x5A));
        }
        return out.toByteArray();
    }
}
