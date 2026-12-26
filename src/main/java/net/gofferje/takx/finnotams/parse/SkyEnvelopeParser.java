package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.api.SkyApiException;

/** Validates the common Sky API envelope {@code {error, errorMessages, data}} and extracts {@code data}. */
public final class SkyEnvelopeParser
{
    private SkyEnvelopeParser()
    {
    }

    /**
     * Parses the response and returns the {@code data} node.
     *
     * @throws SkyApiException on malformed JSON or {@code error == true}
     */
    public static JsonNode requireData(ObjectMapper mapper, String body) throws SkyApiException
    {
        JsonNode root = parse(mapper, body);
        if (root.isArray())
        {
            return root;
        }
        if (root.path("error").asBoolean(false))
        {
            throw new SkyApiException("Sky API error: " + errorMessage(root));
        }
        JsonNode data = root.get("data");
        return data == null || data.isNull() ? mapper.nullNode() : data;
    }

    /**
     * Like {@link #requireData} but returns {@code null} for an error envelope (used for optional lookups
     * such as {@code getaipsupdetailbydesignator} where an unknown designator yields HTTP 200 with
     * {@code error: true}). Malformed JSON still throws.
     */
    public static JsonNode dataOrNull(ObjectMapper mapper, String body) throws SkyApiException
    {
        JsonNode root = parse(mapper, body);
        if (root.isArray())
        {
            return root;
        }
        if (root.path("error").asBoolean(false))
        {
            return null;
        }
        JsonNode data = root.get("data");
        return data == null || data.isNull() ? null : data;
    }

    public static JsonNode parse(ObjectMapper mapper, String body) throws SkyApiException
    {
        if (body == null || body.isBlank())
        {
            throw new SkyApiException("Empty response body");
        }
        try
        {
            JsonNode root = mapper.readTree(body);
            if (root == null || root.isMissingNode())
            {
                throw new SkyApiException("Empty JSON response");
            }
            return root;
        }
        catch (SkyApiException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new SkyApiException("Malformed JSON response: " + e.getMessage(), e);
        }
    }

    public static String errorMessage(JsonNode root)
    {
        JsonNode err = root.get("errorMessages");
        if (err == null || err.isNull())
        {
            return "unknown error";
        }
        if (err.isTextual())
        {
            return err.asText();
        }
        if (err.has("message") && !err.get("message").isNull())
        {
            return err.get("message").asText();
        }
        return err.toString();
    }
}
