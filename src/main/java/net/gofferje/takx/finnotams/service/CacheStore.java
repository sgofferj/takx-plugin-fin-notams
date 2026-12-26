package net.gofferje.takx.finnotams.service;

/** Minimal file abstraction for the plugin cache directory (VFS-backed in TAKX, in-memory in tests). */
public interface CacheStore
{
    String read(String name);

    void write(String name, String content);

    void delete(String name);

    boolean exists(String name);
}
