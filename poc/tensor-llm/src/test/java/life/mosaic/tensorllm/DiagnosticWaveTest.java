package life.mosaic.tensorllm;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class DiagnosticWaveTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void chunksPreserveOrderAndFrameBoundaries() throws Exception {
        File cache = temporary.newFolder();
        DiagnosticWave wave = new DiagnosticWave(cache, 44100);
        assertEquals(0, wave.append(new float[]{0f, .5f, -1f}));
        assertEquals(3, wave.append(new float[]{1f, -.5f}));
        byte[] bytes = Files.readAllBytes(new File(cache, DiagnosticWave.FILE_NAME).toPath());
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(54, bytes.length);
        assertEquals(46, data.getInt(4));
        assertEquals(1, data.getShort(20));
        assertEquals(1, data.getShort(22));
        assertEquals(44100, data.getInt(24));
        assertEquals(16, data.getShort(34));
        assertEquals(10, data.getInt(40));
        data.position(44);
        assertEquals(0, data.getShort());
        assertEquals(16384, data.getShort());
        assertEquals(-32767, data.getShort());
        assertEquals(32767, data.getShort());
        assertEquals(-16383, data.getShort());
    }

    @Test public void oversizedOrInvalidChunkDoesNotReplaceExistingWave() throws Exception {
        File cache = temporary.newFolder();
        DiagnosticWave wave = new DiagnosticWave(cache, 44100);
        wave.append(new float[]{.25f});
        File saved = new File(cache, DiagnosticWave.FILE_NAME);
        byte[] before = Files.readAllBytes(saved.toPath());
        assertThrows(IOException.class, () -> wave.append(new float[2 * 1024 * 1024]));
        assertThrows(IOException.class, () -> wave.append(new float[]{Float.NaN}));
        assertArrayEquals(before, Files.readAllBytes(saved.toPath()));
        assertEquals(1, wave.append(new float[]{0f}));
    }
}
