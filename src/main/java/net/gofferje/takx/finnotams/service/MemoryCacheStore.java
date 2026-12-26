package net.gofferje.takx.finnotams.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory cache store for tests. */
public class MemoryCacheStore implements CacheStore
{
    private final Map<String, String> data = new ConcurrentHashMap<>();

    @Override
    public String read(String name)
    {
        return data.get(name);
    }

    @Override
    public void write(String name, String content)
    {
        if (content != null)
        {
            data.put(name, content);
        }
    }

    @Override
    public void delete(String name)
    {
        data.remove(name);
    }

    @Override
    public boolean exists(String name)
    {
        return data.containsKey(name);
    }
}
