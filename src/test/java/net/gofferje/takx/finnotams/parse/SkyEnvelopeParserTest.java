package net.gofferje.takx.finnotams.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.gofferje.takx.finnotams.api.SkyApiException;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkyEnvelopeParserTest
{
    private final ObjectMapper mapper = new ObjectMapper();

    private String fixture(String name) throws Exception
    {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/" + name))
        {
            assertThat(in).as("fixture " + name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void validEnvelopeExposesDataArray() throws Exception
    {
        JsonNode data = SkyEnvelopeParser.requireData(mapper, fixture("notamdecode.json"));
        assertThat(data.isArray()).isTrue();
        assertThat(data.size()).isGreaterThan(0);
    }

    @Test
    void errorEnvelopeThrowsWithMessage() throws Exception
    {
        String body = "{\"error\":true,\"errorMessages\":{\"message\":\"boom\"},\"data\":null}";
        assertThatThrownBy(() -> SkyEnvelopeParser.requireData(mapper, body))
            .isInstanceOf(SkyApiException.class)
            .hasMessageContaining("boom");
    }

    @Test
    void errorEnvelopeIsMissForDataOrNull() throws Exception
    {
        assertThat(SkyEnvelopeParser.dataOrNull(mapper, fixture("aipsupdetail_EFR1916.json"))).isNull();
        assertThatThrownBy(() -> SkyEnvelopeParser.requireData(mapper,
            fixture("aipsupdetail_EFR1916.json"))).isInstanceOf(SkyApiException.class);
    }

    @Test
    void nullOrEmptyDataBecomesNullNode() throws Exception
    {
        JsonNode data = SkyEnvelopeParser.requireData(mapper,
            "{\"error\":false,\"errorMessages\":null,\"data\":null}");
        assertThat(data.isNull()).isTrue();
    }

    @Test
    void malformedJsonThrowsTypedException() throws Exception
    {
        assertThatThrownBy(() -> SkyEnvelopeParser.requireData(mapper, "{not json"))
            .isInstanceOf(SkyApiException.class)
            .hasMessageContaining("Malformed");
        assertThatThrownBy(() -> SkyEnvelopeParser.requireData(mapper, " "))
            .isInstanceOf(SkyApiException.class);
    }
}
