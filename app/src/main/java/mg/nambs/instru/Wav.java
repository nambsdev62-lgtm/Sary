package mg.nambs.instru;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Écriture d'un WAV stéréo 16 bits 44,1 kHz. */
final class Wav implements AutoCloseable {
    private final RandomAccessFile f;
    private long dataBytes = 0;

    Wav(File file) throws IOException {
        f = new RandomAccessFile(file, "rw");
        f.setLength(0);
        f.write(new byte[44]);
    }

    private static short clip(float v) {
        return (short) Math.max(-32768, Math.min(32767, Math.round(v * 32767f)));
    }

    void write(float[] l, float[] r, int count) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) b.putShort(clip(l[i])).putShort(clip(r[i]));
        f.write(b.array());
        dataBytes += count * 4L;
    }

    @Override
    public void close() throws IOException {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes()).putInt((int) (36 + dataBytes)).put("WAVEfmt ".getBytes());
        h.putInt(16).putShort((short) 1).putShort((short) 2).putInt(44100).putInt(44100 * 4);
        h.putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt((int) dataBytes);
        f.seek(0);
        f.write(h.array());
        f.close();
    }
}
