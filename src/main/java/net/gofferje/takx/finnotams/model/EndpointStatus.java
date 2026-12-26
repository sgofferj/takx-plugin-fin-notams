package net.gofferje.takx.finnotams.model;

import java.time.Instant;

/** Last known status of one API endpoint / poll type. */
public record EndpointStatus(Instant lastSuccess, String lastError, int consecutiveFailures)
{
    public static EndpointStatus initial()
    {
        return new EndpointStatus(null, null, 0);
    }

    public EndpointStatus success(Instant when)
    {
        return new EndpointStatus(when, null, 0);
    }

    public EndpointStatus failure(String error, Instant when)
    {
        return new EndpointStatus(lastSuccess, error, consecutiveFailures + 1);
    }

    public boolean ok()
    {
        return lastError == null;
    }
}
