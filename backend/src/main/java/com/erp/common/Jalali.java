package com.erp.common;

import java.time.LocalDate;

/** Jalali calendar conversion (same break table as jalaali-js). */
public final class Jalali {
    private Jalali() {}

    private static final int[] BREAKS = {-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178};

    public record YMD(int year, int month, int day) {}

    private static int mod(int a, int b) { return ((a % b) + b) % b; }

    /** Returns {leap (0 means leap year), gregorian year, March day of 1 Farvardin}. */
    private static int[] jalCal(int jy) {
        int gy = jy + 621, leapJ = -14, jp = BREAKS[0], jump = 0;
        for (int i = 1; i < BREAKS.length; i++) {
            int jm = BREAKS[i];
            jump = jm - jp;
            if (jy < jm) break;
            leapJ += jump / 33 * 8 + (jump % 33) / 4;
            jp = jm;
        }
        int n = jy - jp;
        leapJ += n / 33 * 8 + (n % 33 + 3) / 4;
        if (jump % 33 == 4 && jump - n == 4) leapJ += 1;
        int leapG = gy / 4 - (gy / 100 + 1) * 3 / 4 - 150;
        int march = 20 + leapJ - leapG;
        if (jump - n < 6) n = n - jump + (jump + 4) / 33 * 33;
        return new int[]{mod(mod(n + 1, 33) - 1, 4), gy, march};
    }

    public static boolean isLeap(int jy) { return jalCal(jy)[0] == 0; }

    public static int monthLength(int jy, int jm) {
        if (jm <= 6) return 31;
        if (jm <= 11) return 30;
        return isLeap(jy) ? 30 : 29;
    }

    public static LocalDate toGregorian(int jy, int jm, int jd) {
        int[] r = jalCal(jy);
        LocalDate farvardin1 = LocalDate.of(r[1], 3, r[2]);
        int dayOfYear = (jm <= 6 ? (jm - 1) * 31 : 186 + (jm - 7) * 30) + jd - 1;
        return farvardin1.plusDays(dayOfYear);
    }

    public static YMD fromGregorian(LocalDate d) {
        int jy = d.getYear() - 621;
        if (d.isBefore(toGregorian(jy, 1, 1))) jy--;
        int doy = (int) (d.toEpochDay() - toGregorian(jy, 1, 1).toEpochDay());
        if (doy < 186) return new YMD(jy, doy / 31 + 1, doy % 31 + 1);
        return new YMD(jy, (doy - 186) / 30 + 7, (doy - 186) % 30 + 1);
    }

    /** Saturday = 0 .. Friday = 6. */
    public static int weekday(LocalDate d) {
        return (d.getDayOfWeek().getValue() + 1) % 7;
    }

    public static String format(LocalDate d) {
        YMD j = fromGregorian(d);
        return String.format("%04d/%02d/%02d", j.year(), j.month(), j.day());
    }
}
