package life.mosaic.tensorllm;

import org.junit.Test;
import static org.junit.Assert.*;

public class BlueVoiceTailTest {
    @Test public void allocatesBoundaryContextWithoutReducingPredictedSpeechFrames() {
        // 44,100 samples/s and 3,072 samples/latent frame, 1.25 s.
        int predicted = (55125 + 3072 - 1) / 3072;
        int allocated = BlueVoice.synthesisFrames(1.25f, 44100, 3072);
        assertEquals(predicted + 2, allocated);
        assertEquals(predicted * 3072,
                BlueVoice.trimVocoderEdges(new float[allocated * 3072], 3072).length);
    }

    @Test public void removesBothVocoderArtifactsWithoutChangingInteriorSamples() {
        float[] raw = {9f, 9f, .2f, .3f, .4f, -9f, -9f};
        assertArrayEquals(new float[]{.2f, .3f, .4f},
                BlueVoice.trimVocoderEdges(raw, 2), 0f);
    }

    @Test public void preservesVeryShortAudio() {
        float[] raw = {.1f, .2f, .3f, .4f};
        assertSame(raw, BlueVoice.trimVocoderEdges(raw, 2));
    }
}
