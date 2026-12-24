package life.mosaic.tensorllm;

import org.junit.Test;
import static org.junit.Assert.*;

public class BlueVoiceTailTest {
    @Test public void keepsFinalVocoderFrameEvenWhenItContainsSpeech() {
        float[] raw = {0f, .01f, .2f, .3f, .4f, .5f, .6f};
        assertArrayEquals(new float[]{.2f, .3f, .4f, .5f, .6f},
                BlueVoice.trimLeadingFrame(raw, 2), 0f);
    }

    @Test public void preservesVeryShortAudio() {
        float[] raw = {.1f, .2f, .3f, .4f};
        assertSame(raw, BlueVoice.trimLeadingFrame(raw, 2));
    }
}
