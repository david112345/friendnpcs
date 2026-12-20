package dev.friendnpcs.webconsole;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Follows logs/latest.log (everything the server prints, including command output) and keeps the
 * last few thousand lines, numbered, so browsers can catch up from where they left off.
 */
final class LogTail implements Runnable {

    record Line(long seq, String text) {
    }

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;\\d]*[A-Za-z]");

    private final Path file;
    private final int keep;
    private final ArrayDeque<Line> lines = new ArrayDeque<>();
    private long seq;
    private volatile boolean running = true;
    private Thread thread;

    LogTail(Path file, int keep) {
        this.file = file;
        this.keep = Math.max(100, keep);
    }

    void start() {
        thread = new Thread(this, "WebConsole-LogTail");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        synchronized (this) {
            notifyAll();
        }
    }

    /** Lines after {@code after} (all kept lines for -1). Waits up to {@code waitMs} if there are none yet. */
    synchronized List<Line> since(long after, long waitMs) throws InterruptedException {
        long until = System.currentTimeMillis() + waitMs;
        while (running && (lines.isEmpty() || lines.peekLast().seq() <= after)) {
            long left = until - System.currentTimeMillis();
            if (left <= 0) break;
            wait(left);
        }
        List<Line> out = new ArrayList<>();
        for (Line l : lines) if (l.seq() > after) out.add(l);
        return out;
    }

    private synchronized void add(String text) {
        text = ANSI.matcher(text).replaceAll("");
        lines.addLast(new Line(++seq, text));
        while (lines.size() > keep) lines.removeFirst();
        notifyAll();
    }

    @Override
    public void run() {
        long pos = -1;
        StringBuilder partial = new StringBuilder();
        byte[] buf = new byte[64 * 1024];
        while (running) {
            try {
                if (!Files.exists(file)) {
                    Thread.sleep(1000);
                    continue;
                }
                try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
                    long len = f.length();
                    if (pos < 0) {
                        // first look: start a little way back so the page opens with recent history
                        pos = Math.max(0, len - 512 * 1024);
                        if (pos > 0) {
                            f.seek(pos);
                            f.readLine(); // skip the partial first line
                            pos = f.getFilePointer();
                        }
                    }
                    if (len < pos) { // the log rolled over to a new file
                        pos = 0;
                        partial.setLength(0);
                        add("---- new log file ----");
                    }
                    if (len > pos) {
                        f.seek(pos);
                        java.io.ByteArrayOutputStream chunk = new java.io.ByteArrayOutputStream();
                        int n;
                        while (pos + chunk.size() < len && (n = f.read(buf, 0, (int) Math.min(buf.length, len - pos - chunk.size()))) > 0) {
                            chunk.write(buf, 0, n);
                        }
                        pos += chunk.size();
                        partial.append(chunk.toString(StandardCharsets.UTF_8));
                        int nl;
                        while ((nl = partial.indexOf("\n")) >= 0) {
                            String line = partial.substring(0, nl);
                            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                            add(line);
                            partial.delete(0, nl + 1);
                        }
                    }
                }
                Thread.sleep(250);
            } catch (InterruptedException e) {
                return;
            } catch (IOException e) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }
}
