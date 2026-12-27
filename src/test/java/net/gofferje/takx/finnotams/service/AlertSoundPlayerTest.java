package net.gofferje.takx.finnotams.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFormat;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AlertSoundPlayerTest
{
    @Test
    void generatedChimeHasExpectedShapeAndTwoNonSilentTones()
    {
        AudioFormat format = new AudioFormat(22050f, 16, 1, true, false);
        byte[] pcm = AlertSoundPlayer.generateChime(format);

        int sampleRate = Math.round(format.getSampleRate());
        int expectedSamples = Math.round(sampleRate * 0.42f);
        assertThat(format.getChannels()).isEqualTo(1);
        assertThat(format.getSampleSizeInBits()).isEqualTo(16);
        assertThat(pcm).hasSize(expectedSamples * 2);

        int maxAbs = 0;
        int firstTonePeak = 0;
        int secondTonePeak = 0;
        int gapPeak = 0;
        for (int i = 0; i < expectedSamples; i++)
        {
            short sample = (short) ((pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8));
            int abs = Math.abs((int) sample);
            maxAbs = Math.max(maxAbs, abs);
            double t = i / (double) sampleRate;
            if (t >= 0.02 && t < 0.12)
            {
                firstTonePeak = Math.max(firstTonePeak, abs);
            }
            else if (t >= 0.20 && t < 0.38)
            {
                secondTonePeak = Math.max(secondTonePeak, abs);
            }
            else if (t >= 0.145 && t < 0.165)
            {
                gapPeak = Math.max(gapPeak, abs);
            }
        }
        assertThat(maxAbs).isBetween(1000, (int) Math.round(0.33 * Short.MAX_VALUE));
        assertThat(firstTonePeak).isGreaterThan(5000);
        assertThat(secondTonePeak).isGreaterThan(5000);
        assertThat(gapPeak).isZero();
    }

    @Test
    void validatesAndRejectsUnusableSoundFiles(@TempDir Path dir) throws Exception
    {
        assertThat(AlertSoundPlayer.isUsableAudioFile(null)).isFalse();
        assertThat(AlertSoundPlayer.isUsableAudioFile("")).isFalse();
        assertThat(AlertSoundPlayer.isUsableAudioFile(dir.resolve("missing.wav").toString())).isFalse();

        Path empty = dir.resolve("empty.wav");
        Files.createFile(empty);
        assertThat(AlertSoundPlayer.isUsableAudioFile(empty.toString())).isFalse();

        Path bogus = dir.resolve("not-audio.wav");
        Files.write(bogus, new byte[] {1, 2, 3, 4});
        assertThat(AlertSoundPlayer.isUsableAudioFile(bogus.toString())).isTrue();
        assertThat(AlertSoundPlayer.playFile(bogus.toString())).isFalse();
        assertThat(AlertSoundPlayer.playFile(dir.resolve("missing.wav").toString())).isFalse();
    }

    @Test
    void chimeScalesWithSampleRate()
    {
        byte[] low = AlertSoundPlayer.generateChime(new AudioFormat(8000f, 16, 1, true, false));
        byte[] high = AlertSoundPlayer.generateChime(new AudioFormat(44100f, 16, 1, true, false));
        assertThat(low.length).isLessThan(high.length);
        assertThat(low.length).isEqualTo(Math.round(8000f * 0.42f) * 2);
        assertThat(high.length).isEqualTo(Math.round(44100f * 0.42f) * 2);
    }
}
