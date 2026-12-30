package trepstudio;

/** Палитра от тени к блику. Все наборы придуманы для этого мода. */
record Palette(String name, int... stops) {
    static final Palette[] ALL = {
            of("Жар", 0x2A0505, 0x8E1B0A, 0xE8501A, 0xFFA63D, 0xFFF0B8),
            of("Иней", 0x0B1B3A, 0x1F5C9E, 0x4DB4E6, 0xA8ECFF, 0xFFFFFF),
            of("Неон", 0x120032, 0x5B0FC4, 0xE01FD0, 0xFF6BE0, 0xC8FFF7),
            of("Аметист", 0x1C0B33, 0x4A2088, 0x8A4FD6, 0xC59BFF, 0xF6EAFF),
            of("Рубин", 0x24020C, 0x7A0A22, 0xC81E3E, 0xFF6B7D, 0xFFE0DC),
            of("Изумруд", 0x03200F, 0x0B6236, 0x1FB565, 0x7CF0A0, 0xEFFFE6),
            of("Слиток", 0x3A1C04, 0x9A5A0C, 0xE6A41C, 0xFFDD5C, 0xFFFBDC),
            of("Глубина", 0x021420, 0x06475C, 0x0E8F98, 0x55DCC8, 0xE2FFF4),
            of("Сакура", 0x3A1026, 0x9C3560, 0xEC7BA4, 0xFFBCD2, 0xFFF5F8),
            of("Кислота", 0x101C02, 0x3F6B05, 0x8FD10C, 0xD6FF45, 0xFCFFD6),
            of("Закат", 0x1D0B3E, 0x7B1E6D, 0xE84A5F, 0xFF9A5A, 0xFFE9A0),
            of("Полночь", 0x05060F, 0x151B3D, 0x2F3C86, 0x6F86E0, 0xDCE6FF),
            of("Обсидиан", 0x050408, 0x17121F, 0x352A4A, 0x6A5590, 0xC9B4F2),
            of("Кость", 0x2C2620, 0x7A6B58, 0xBDAE94, 0xE6DCC6, 0xFFFFFF),
            of("Медь", 0x2A0F07, 0x7E3A1E, 0xC96F42, 0xF2A97C, 0xFFE8D6),
            of("Призрак", 0x1A2B2B, 0x4B7A74, 0x92CDBF, 0xCFF5EA, 0xFFFFFF),
            of("Сталь", 0x0E1116, 0x3B444F, 0x7E8C9A, 0xC2CDD6, 0xFFFFFF),
            of("Арбуз", 0x0B2A12, 0x2E8B3D, 0xF2435A, 0xFF8E8E, 0xFFF0EA),
    };

    private static Palette of(String name, int... stops) {
        return new Palette(name, stops);
    }

    /** Палитра из одного цвета: тени холоднее, блики теплее и светлее. */
    static Palette from(int color) {
        float[] c = Color.toHsv(color);
        return new Palette("Свой цвет",
                Color.hsv(c[0] - 0.05f, Math.min(1, c[1] * 1.15f), c[2] * 0.16f),
                Color.hsv(c[0] - 0.025f, Math.min(1, c[1] * 1.08f), c[2] * 0.52f),
                color,
                Color.hsv(c[0] + 0.015f, c[1] * 0.68f, Math.min(1, c[2] * 1.12f + 0.12f)),
                Color.hsv(c[0] + 0.03f, c[1] * 0.2f, Math.min(1, c[2] * 1.2f + 0.3f)));
    }

    /** t от 0 (тень) до 1 (блик). */
    int at(float t) {
        float p = Math.max(0, Math.min(1, t)) * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) p);
        return Color.mix(0xFF000000 | stops[i], 0xFF000000 | stops[i + 1], p - i);
    }

    /** Для движущихся узоров: доходит до блика и плавно возвращается. */
    int loop(float t) {
        float p = t - (float) Math.floor(t);
        return at(0.18f + 0.78f * (p < 0.5f ? p * 2 : 2 - p * 2));
    }
}
