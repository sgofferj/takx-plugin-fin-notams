package net.gofferje.takx.finnotams.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Plays alerts through the Linux desktop's default PulseAudio/PipeWire sink. Java Sound otherwise
 * tends to select the first ALSA hardware device, which need not be the desktop's active output.
 */
final class PulseAudioPlayer implements AlertSoundPlayer.AudioOutput
{
    private static final Logger LOG = LoggerFactory.getLogger(PulseAudioPlayer.class);
    private static final long PROCESS_TIMEOUT_SECONDS = 60;

    private final boolean linux;
    private final String executable;

    PulseAudioPlayer()
    {
        this(System.getProperty("os.name", ""), "paplay");
    }

    PulseAudioPlayer(String osName, String executable)
    {
        this.linux = osName != null && osName.toLowerCase(Locale.ROOT).contains("linux");
        this.executable = executable;
    }

    @Override
    public boolean playFile(String path)
    {
        if (!linux || path == null || path.isBlank())
        {
            return false;
        }
        List<String> command = baseCommand();
        command.add(path);
        return run(command, null);
    }

    @Override
    public boolean playPcm(AudioFormat format, byte[] pcm)
    {
        List<String> command = pcmCommand(format);
        if (command == null || pcm == null || pcm.length == 0)
        {
            return false;
        }
        return run(command, pcm);
    }

    /** Returns the raw-PCM command, or null when the host/format cannot use this backend. */
    List<String> pcmCommand(AudioFormat format)
    {
        if (!linux || format == null
            || !AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
            || format.getSampleSizeInBits() != 16 || format.isBigEndian()
            || format.getChannels() <= 0 || format.getSampleRate() <= 0)
        {
            return null;
        }
        List<String> command = baseCommand();
        command.add("--raw");
        command.add("--format=s16le");
        command.add("--rate=" + Math.round(format.getSampleRate()));
        command.add("--channels=" + format.getChannels());
        return command;
    }

    private List<String> baseCommand()
    {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add("--playback");
        command.add("--device=@DEFAULT_SINK@");
        command.add("--client-name=FinNOTAM");
        command.add("--stream-name=New-object alert");
        return command;
    }

    private boolean run(List<String> command, byte[] pcm)
    {
        Process process = null;
        try
        {
            process = new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
            try (OutputStream input = process.getOutputStream())
            {
                if (pcm != null)
                {
                    input.write(pcm);
                }
            }
            if (!process.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            {
                LOG.debug("Desktop audio command timed out: {}", executable);
                return false;
            }
            if (process.exitValue() != 0)
            {
                LOG.debug("Desktop audio command exited with status {}", process.exitValue());
                return false;
            }
            return true;
        }
        catch (IOException e)
        {
            LOG.debug("Desktop audio command unavailable: {}", e.toString());
            return false;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            LOG.debug("Desktop audio playback interrupted");
            return false;
        }
        finally
        {
            if (process != null && process.isAlive())
            {
                process.destroyForcibly();
            }
        }
    }
}
