package net.gofferje.takx.finnotams.format;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NaturalOrderTest
{
    @Test
    void sortsRestrictedAreaDesignatorsNumerically()
    {
        List<String> values = new ArrayList<>(List.of(
            "EFR100", "EFR99", "EFR10", "EFR1", "EFR101", "EFR125", "EFR12", "EFR11"));
        values.sort(NaturalOrder.INSTANCE);
        assertThat(values).containsExactly(
            "EFR1", "EFR10", "EFR11", "EFR12", "EFR99", "EFR100", "EFR101", "EFR125");
    }

    @Test
    void handlesSuffixesCaseAndLeadingZeros()
    {
        List<String> values = new ArrayList<>(List.of(
            "EFR100B", "EFR100", "EFR100A", "efr99b", "EFR99A", "EFR099"));
        values.sort(NaturalOrder.INSTANCE);
        assertThat(values).containsExactly(
            "EFR99A", "efr99b", "EFR099", "EFR100", "EFR100A", "EFR100B");
    }

    @Test
    void comparesNullsLastAndHandlesNotamNumbers()
    {
        List<String> values = new ArrayList<>(List.of("A10/26", "A2/26", "A100/26", "A1/26"));
        values.sort(NaturalOrder.INSTANCE);
        assertThat(values).containsExactly("A1/26", "A2/26", "A10/26", "A100/26");
        assertThat(NaturalOrder.INSTANCE.compare(null, "EFR1")).isPositive();
        assertThat(NaturalOrder.INSTANCE.compare("EFR1", null)).isNegative();
        assertThat(NaturalOrder.INSTANCE.compare(null, null)).isZero();
    }
}
