package dev.friendnpcs.chestsearch;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.function.BiConsumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.io.ByteArrayInputStream;

/** Reads saved chunks straight from the world's files, only to rule out the ones that can't have the item. Never writes. */
final class RegionFiles {

    private RegionFiles() {
    }

    /** Calls back with every chunk in the file that might have it. One that can't be read counts as "might". */
    static void search(File file, byte[][][] marks, BiConsumer<Integer, Integer> might) throws IOException {
        String[] n = file.getName().split("\\.");
        if (n.length != 4 || file.length() < 8192) return;
        int rx, rz;
        try {
            rx = Integer.parseInt(n[1]);
            rz = Integer.parseInt(n[2]);
        } catch (NumberFormatException e) {
            return;
        }
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            int[] at = new int[1024];
            byte[] head = new byte[4096];
            f.readFully(head);
            for (int i = 0; i < 1024; i++) at[i] = (head[i * 4] & 255) << 16 | (head[i * 4 + 1] & 255) << 8 | head[i * 4 + 2] & 255;
            for (int i = 0; i < 1024; i++) {
                if (at[i] == 0) continue;
                int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
                boolean yes;
                try {
                    byte[] data = read(f, at[i] * 4096L, new File(file.getParentFile(), "c." + cx + "." + cz + ".mcc"));
                    yes = data == null || any(data, marks);
                } catch (IOException | RuntimeException e) {
                    yes = true; // being saved right now, or damaged: let the server look
                }
                if (yes) might.accept(cx, cz);
            }
        }
    }

    /** Null if it's packed in a way this can't unpack. */
    private static byte[] read(RandomAccessFile f, long pos, File big) throws IOException {
        f.seek(pos);
        int len = f.readInt() - 1, how = f.readUnsignedByte();
        byte[] raw;
        if ((how & 128) != 0) {
            raw = Files.readAllBytes(big.toPath());
        } else {
            if (len < 0 || len > 1 << 20) throw new IOException("bad length");
            raw = new byte[len];
            f.readFully(raw);
        }
        InputStream in = new ByteArrayInputStream(raw);
        switch (how & 127) {
            case 1 -> in = new GZIPInputStream(in);
            case 2 -> in = new InflaterInputStream(in);
            case 3 -> {
            }
            default -> {
                return null;
            }
        }
        try (DataInputStream d = new DataInputStream(in)) {
            return d.readAllBytes();
        }
    }

    private static boolean any(byte[] data, byte[][][] marks) {
        for (byte[][] all : marks) {
            boolean ok = true;
            for (byte[] m : all) if (!has(data, m)) {
                ok = false;
                break;
            }
            if (ok) return true;
        }
        return false;
    }

    private static boolean has(byte[] data, byte[] what) {
        byte last = what[what.length - 1];
        outer:
        for (int i = what.length - 1; i < data.length; i++) {
            if (data[i] != last) continue;
            for (int k = 0; k < what.length - 1; k++) if (data[i - what.length + 1 + k] != what[k]) continue outer;
            return true;
        }
        return false;
    }
}
