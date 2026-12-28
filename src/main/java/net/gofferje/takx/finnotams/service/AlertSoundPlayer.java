package net.gofferje.takx.finnotams.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.awt.Toolkit;
import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Plays an optional user-selected audio file, or a short generated two-tone chime when no file is
 * configured (or the file cannot be played), on a daemon thread. Prefers the Linux desktop's
 * default audio sink, then Java Sound, and finally the system beep when no output is available.
 */
public final class AlertSoundPlayer
{
    private static final Logger LOG = LoggerFactory.getLogger(AlertSoundPlayer.class);
    private static final float SAMPLE_RATE = 22050f;
    private static final AtomicInteger THREAD_COUNTER = new AtomicInteger();

    interface AudioOutput
    {
        boolean playFile(String path);

        boolean playPcm(AudioFormat format, byte[] pcm);
    }

    private static final class JavaSoundOutput implements AudioOutput
    {
        @Override
        public boolean playFile(String path)
        {
            return AlertSoundPlayer.playFile(path);
        }

        @Override
        public boolean playPcm(AudioFormat format, byte[] pcm)
        {
            return AlertSoundPlayer.playPcm(format, pcm);
        }
    }

    private final ExecutorService executor;
    private final List<AudioOutput> outputs;

    public AlertSoundPlayer()
    {
        this(List.of(new PulseAudioPlayer(), new JavaSoundOutput()));
    }

    AlertSoundPlayer(List<AudioOutput> outputs)
    {
        this.outputs = List.copyOf(outputs);
        executor = Executors.newSingleThreadExecutor(r ->
        {
            Thread thread = new Thread(r, "FinNOTAM-alert-sound-" + THREAD_COUNTER.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Plays the built-in two-tone chime. */
    public void play()
    {
        play(null);
    }

    /**
     * Plays the configured audio file if usable; otherwise plays the built-in chime (with system
     * beep fallback when no audio output is available).
     */
    public void play(String soundFile)
    {
        try
        {
            executor.execute(() -> playNow(soundFile));
        }
        catch (RejectedExecutionException e)
        {
            LOG.debug("Alert sound player is shut down");
        }
    }

    void playNow(String soundFile)
    {
        String selectedFile = soundFile == null ? "" : soundFile.trim();
        if (isUsableAudioFile(selectedFile))
        {
            for (AudioOutput output : outputs)
            {
                try
                {
                    if (output.playFile(selectedFile))
                    {
                        return;
                    }
                }
                catch (Throwable t)
                {
                    LOG.debug("Alert sound file '{}' failed on {}: {}", selectedFile,
                        output.getClass().getSimpleName(), t.toString());
                }
            }
            LOG.debug("Alert sound file '{}' could not be played, using built-in chime", selectedFile);
        }

        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
        byte[] pcm = generateChime(format);
        for (AudioOutput output : outputs)
        {
            try
            {
                if (output.playPcm(format, pcm))
                {
                    return;
                }
            }
            catch (Throwable t)
            {
                LOG.debug("Built-in chime failed on {}: {}", output.getClass().getSimpleName(), t.toString());
            }
        }

        LOG.warn("Alert sound playback failed on all audio outputs, falling back to system beep");
        try
        {
            Toolkit.getDefaultToolkit().beep();
        }
        catch (Throwable beepError)
        {
            LOG.debug("System beep failed: {}", beepError.toString());
        }
    }

    private static boolean playPcm(AudioFormat format, byte[] pcm)
    {
        try (SourceDataLine line = AudioSystem.getSourceDataLine(format))
        {
            line.open(format, 4096);
            line.start();
            int offset = 0;
            while (offset < pcm.length)
            {
                int written = line.write(pcm, offset, pcm.length - offset);
                if (written <= 0)
                {
                    break;
                }
                offset += written;
            }
            line.drain();
            line.stop();
            return true;
        }
        catch (Throwable t)
        {
            LOG.debug("Java Sound PCM playback failed: {}", t.toString());
            return false;
        }
    }

    /** Plays a WAV/AIFF/AU file through Java Sound. Returns false if the file cannot be opened/played. */
    static boolean playFile(String path)
    {
        if (!isUsableAudioFile(path))
        {
            return false;
        }
        try (AudioInputStream source = AudioSystem.getAudioInputStream(new File(path)))
        {
            AudioFormat srcFormat = source.getFormat();
            AudioFormat pcmFormat = toPcmFormat(srcFormat);
            AudioInputStream stream = pcmFormat.equals(srcFormat)
                ? source : AudioSystem.getAudioInputStream(pcmFormat, source);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(pcmFormat))
            {
                line.open(pcmFormat, 4096);
                line.start();
                byte[] buffer = new byte[4096];
                int read;
                while ((read = stream.read(buffer)) > 0)
                {
                    int offset = 0;
                    while (offset < read)
                    {
                        int written = line.write(buffer, offset, read - offset);
                        if (written <= 0)
                        {
                            break;
                        }
                        offset += written;
                    }
                }
                line.drain();
                line.stop();
                return true;
            }
        }
        catch (Exception e)
        {
            LOG.debug("Could not play alert sound file '{}': {}", path, e.toString());
            return false;
        }
    }

    static boolean isUsableAudioFile(String path)
    {
        if (path == null || path.isBlank())
        {
            return false;
        }
        File file = new File(path.trim());
        return file.isFile() && file.canRead() && file.length() > 0;
    }

    private static AudioFormat toPcmFormat(AudioFormat src)
    {
        AudioFormat.Encoding enc = src.getEncoding();
        if ((AudioFormat.Encoding.PCM_SIGNED.equals(enc) || AudioFormat.Encoding.PCM_UNSIGNED.equals(enc))
            && (src.getSampleSizeInBits() == 8 || src.getSampleSizeInBits() == 16))
        {
            return src;
        }
        return new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, src.getSampleRate(), 16,
            src.getChannels(), src.getChannels() * 2, src.getSampleRate(), false);
    }

    public void close()
    {
        executor.shutdownNow();
    }

    static byte[] generateChime(AudioFormat format)
    {
        int sampleRate = Math.round(format.getSampleRate());
        int totalSamples = Math.round(sampleRate * 0.42f);
        byte[] pcm = new byte[totalSamples * 2];
        double firstStart = 0.0;
        double firstEnd = 0.14;
        double secondStart = 0.17;
        double secondEnd = 0.40;
        double fade = 0.012;
        for (int i = 0; i < totalSamples; i++)
        {
            double t = i / (double) sampleRate;
            double value = 0.0;
            if (t >= firstStart && t < firstEnd)
            {
                double local = t - firstStart;
                double duration = firstEnd - firstStart;
                double envelope = Math.min(1.0, Math.min(local, duration - local) / fade);
                value = Math.sin(2.0 * Math.PI * 880.0 * local) * Math.max(0.0, envelope) * 0.32;
            }
            else if (t >= secondStart && t < secondEnd)
            {
                double local = t - secondStart;
                double duration = secondEnd - secondStart;
                double envelope = Math.min(1.0, Math.min(local, duration - local) / fade);
                value = Math.sin(2.0 * Math.PI * 1320.0 * local) * Math.max(0.0, envelope) * 0.32;
            }
            short sample = (short) Math.round(value * Short.MAX_VALUE);
            pcm[i * 2] = (byte) (sample & 0xFF);
            pcm[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
        }
        return pcm;
    }
}
