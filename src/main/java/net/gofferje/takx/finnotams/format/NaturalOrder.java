package net.gofferje.takx.finnotams.format;

import java.util.Comparator;

/**
 * Case-insensitive natural string order: digit runs are compared numerically so e.g.
 * EFR2 &lt; EFR10 &lt; EFR99 &lt; EFR100. Used for table sorting.
 */
public final class NaturalOrder implements Comparator<String>
{
    public static final NaturalOrder INSTANCE = new NaturalOrder();

    private NaturalOrder()
    {
    }

    @Override
    public int compare(String a, String b)
    {
        if (a == b)
        {
            return 0;
        }
        if (a == null)
        {
            return 1;
        }
        if (b == null)
        {
            return -1;
        }
        int i = 0;
        int j = 0;
        int lenA = a.length();
        int lenB = b.length();
        while (i < lenA && j < lenB)
        {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb))
            {
                int startA = i;
                while (i < lenA && Character.isDigit(a.charAt(i)))
                {
                    i++;
                }
                int startB = j;
                while (j < lenB && Character.isDigit(b.charAt(j)))
                {
                    j++;
                }
                int cmp = compareNumbers(a, startA, i, b, startB, j);
                if (cmp != 0)
                {
                    return cmp;
                }
                continue;
            }
            char ua = Character.toLowerCase(ca);
            char ub = Character.toLowerCase(cb);
            if (ua != ub)
            {
                return Character.compare(ua, ub);
            }
            i++;
            j++;
        }
        if (i < lenA)
        {
            return 1;
        }
        if (j < lenB)
        {
            return -1;
        }
        // Naturally equal (e.g. case differences); tie-break deterministically.
        int raw = a.compareTo(b);
        return raw;
    }

    private static int compareNumbers(String a, int startA, int endA, String b, int startB, int endB)
    {
        int aSig = startA;
        while (aSig < endA - 1 && a.charAt(aSig) == '0')
        {
            aSig++;
        }
        int bSig = startB;
        while (bSig < endB - 1 && b.charAt(bSig) == '0')
        {
            bSig++;
        }
        int lenA = endA - aSig;
        int lenB = endB - bSig;
        if (lenA != lenB)
        {
            return Integer.compare(lenA, lenB);
        }
        for (int k = 0; k < lenA; k++)
        {
            char ca = a.charAt(aSig + k);
            char cb = b.charAt(bSig + k);
            if (ca != cb)
            {
                return Character.compare(ca, cb);
            }
        }
        // Numerically equal; prefer the shorter/less-zero-padded spelling first (stable order).
        return Integer.compare(endA - startA, endB - startB);
    }
}
