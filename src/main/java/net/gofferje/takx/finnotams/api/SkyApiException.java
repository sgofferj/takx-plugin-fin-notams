package net.gofferje.takx.finnotams.api;

/** Typed API or payload error. */
public class SkyApiException extends Exception
{
    public SkyApiException(String message)
    {
        super(message);
    }

    public SkyApiException(String message, Throwable cause)
    {
        super(message, cause);
    }
}
