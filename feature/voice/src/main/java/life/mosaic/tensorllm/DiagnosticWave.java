package life.mosaic.tensorllm;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Test-only mono PCM16 WAV of the synthesized output, before AudioTrack.
 * Never accepts microphone data. Each appended chunk leaves a readable WAV. */
final class DiagnosticWave {
    static final String FILE_NAME = "voice-diagnostic-generated.wav";
    private static final int MAX_DATA_BYTES = 4 * 1024 * 1024;
    private static final int HEADER_BYTES = 44;
    private final File file;
    private final int sampleRate;
    private int frames;

    DiagnosticWave(File cache, int sampleRate) throws IOException {
        if (sampleRate < 16000 || sampleRate > 48000) throw new IOException("Invalid sample rate");
        this.sampleRate = sampleRate;
        file = new File(cache, FILE_NAME);
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.setLength(0);
            out.write(header(0));
        }
    }

    /** Returns the starting frame of this chunk in the generated-only WAV. */
    int append(float[] audio) throws IOException {
        if (audio.length == 0 || (frames + (long) audio.length) * 2 > MAX_DATA_BYTES)
            throw new IOException("Diagnostic WAV size out of bounds");
        ByteBuffer pcm = ByteBuffer.allocate(audio.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (float sample : audio) {
            if (!Float.isFinite(sample)) throw new IOException("Invalid diagnostic audio");
            pcm.putShort((short) Math.round(Math.max(-1f, Math.min(1f, sample)) * 32767f));
        }
        int startFrame = frames;
        int nextFrames = frames + audio.length;
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            if (out.length() != HEADER_BYTES + (long) frames * 2)
                throw new IOException("Diagnostic WAV changed unexpectedly");
            out.seek(out.length());
            out.write(pcm.array());
            out.seek(0);
            out.write(header(nextFrames * 2));
            out.getFD().sync();
        }
        frames = nextFrames;
        return startFrame;
    }

    private byte[] header(int dataBytes) {
        return ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[]{'R','I','F','F'}).putInt(36 + dataBytes)
                .put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(sampleRate)
                .putInt(sampleRate * 2).putShort((short) 2).putShort((short) 16)
                .put(new byte[]{'d','a','t','a'}).putInt(dataBytes).array();
    }
}
