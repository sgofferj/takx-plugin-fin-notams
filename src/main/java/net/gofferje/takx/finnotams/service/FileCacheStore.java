package net.gofferje.takx.finnotams.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Cache store backed by a directory (the plugin's VFS family root dir in TAKX). */
public class FileCacheStore implements CacheStore
{
    private final File dir;

    public FileCacheStore(File dir)
    {
        this.dir = dir;
        if (dir != null && !dir.exists())
        {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
    }

    private File file(String name)
    {
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        return new File(dir, safe);
    }

    @Override
    public String read(String name)
    {
        File f = file(name);
        if (!f.isFile())
        {
            return null;
        }
        try
        {
            return Files.readString(f.toPath(), StandardCharsets.UTF_8);
        }
        catch (IOException e)
        {
            return null;
        }
    }

    @Override
    public void write(String name, String content)
    {
        if (content == null)
        {
            return;
        }
        File f = file(name);
        try
        {
            if (dir != null && !dir.exists())
            {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File tmp = new File(dir, f.getName() + ".tmp");
            Files.writeString(tmp.toPath(), content, StandardCharsets.UTF_8);
            try
            {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            }
            catch (IOException atomicUnsupported)
            {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        catch (IOException e)
        {
            // cache write best-effort; ignore
        }
    }

    @Override
    public void delete(String name)
    {
        File f = file(name);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    @Override
    public boolean exists(String name)
    {
        return file(name).isFile();
    }
}
