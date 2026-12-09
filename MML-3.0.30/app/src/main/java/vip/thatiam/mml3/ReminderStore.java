package vip.thatiam.mml3;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Private snapshots of the cards chosen with Notify. Only the reminder worker writes here. */
final class ReminderStore {
    static final class Card {
        final String title, body;
        final long when;
        Card(String title, String body, long when) {
            this.title = title;
            this.body = body;
            this.when = when;
        }
    }

    private static final int FORMAT = 0x4d4d4c31; // MML1
    private final Path file;

    ReminderStore(Path directory) { file = directory.resolve("reminders-v1"); }

    // Missing means an earlier install may have cards to import. An empty, valid
    // file means the user has no pins, including after an explicit Clear.
    Map<String, Card> read() throws IOException {
        Map<String, Card> cards = new LinkedHashMap<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != FORMAT) throw new IOException("Unknown reminder format");
            int count = in.readInt();
            if (count < 0) throw new IOException("Invalid reminder count");
            for (int i = 0; i < count; i++) {
                String tag = in.readUTF();
                Card card = new Card(in.readUTF(), in.readUTF(), in.readLong());
                if (tag.isEmpty() || cards.put(tag, card) != null) throw new IOException("Invalid reminder tag");
            }
            if (in.read() != -1) throw new IOException("Unexpected reminder data");
        } catch (NoSuchFileException missing) {
            return null;
        }
        return cards;
    }

    // A failed write or process death before the rename leaves the old selection intact.
    void write(Map<String, Card> cards) throws IOException {
        Path pending = file.resolveSibling("reminders-v1.tmp");
        try {
            try (FileOutputStream raw = new FileOutputStream(pending.toFile());
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(raw))) {
                out.writeInt(FORMAT);
                out.writeInt(cards.size());
                for (Map.Entry<String, Card> entry : cards.entrySet()) {
                    Card c = entry.getValue();
                    out.writeUTF(entry.getKey());
                    out.writeUTF(c.title);
                    out.writeUTF(c.body);
                    out.writeLong(c.when);
                }
                out.flush();
                raw.getFD().sync();
            }
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
