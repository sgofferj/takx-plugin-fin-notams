package net.gofferje.takx.finnotams.service;

import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFormat;

import static org.assertj.core.api.Assertions.assertThat;

class PulseAudioPlayerTest
{
    @Test
    void rawChimeCommandTargetsTheDesktopDefaultSink()
    {
        PulseAudioPlayer player = new PulseAudioPlayer("Linux", "paplay");
        AudioFormat format = new AudioFormat(22050f, 16, 1, true, false);

        assertThat(player.pcmCommand(format)).containsExactly(
            "paplay", "--playback", "--device=@DEFAULT_SINK@", "--client-name=FinNOTAM",
            "--stream-name=New-object alert", "--raw", "--format=s16le", "--rate=22050",
            "--channels=1");
    }

    @Test
    void rejectsUnsupportedFormatsAndNonLinuxHosts()
    {
        PulseAudioPlayer linux = new PulseAudioPlayer("Linux", "paplay");
        PulseAudioPlayer windows = new PulseAudioPlayer("Windows 11", "paplay");
        AudioFormat littleEndian = new AudioFormat(22050f, 16, 1, true, false);
        AudioFormat bigEndian = new AudioFormat(22050f, 16, 1, true, true);
        AudioFormat eightBit = new AudioFormat(22050f, 8, 1, true, false);

        assertThat(linux.pcmCommand(bigEndian)).isNull();
        assertThat(linux.pcmCommand(eightBit)).isNull();
        assertThat(windows.pcmCommand(littleEndian)).isNull();
    }
}
