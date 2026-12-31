package np.paisaledger;

enum Appearance {
    LIGHT("Light", R.style.AppTheme,
        new Palette(0xfff7f5f0, 0xffffffff, 0xff17171a, 0xff63625e, 0xff2f7a52, 0xffffffff,
            0xffeeebe4, 0xffe0dcd3, 0xffa8503a, 0xfff3e8e1)),
    DARK("Dark", R.style.AppThemeAmoled,
        new Palette(0xff000000, 0xff161618, 0xfff3f1ec, 0xffa3a29e, 0xff8fbfa0, 0xff0b0b0c,
            0xff161618, 0xff29292d, 0xffd89580, 0xff291e1a)),
    SYSTEM("System", 0, null);

    record Palette(int page, int surface, int ink, int muted, int accent, int onAccent,
                   int tint, int border, int expense, int expenseTint) {
        boolean isDark() { return ((page >>> 16) & 255) < 128; }
    }

    final String label;
    final int style;
    final Palette palette;

    Appearance(String label, int style, Palette palette) {
        this.label = label;
        this.style = style;
        this.palette = palette;
    }

    static Appearance from(String value) {
        // Preserve existing AMOLED preferences after merging them into Dark.
        if ("AMOLED".equals(value)) return DARK;
        for (Appearance option : values()) {
            if (option.name().equals(value)) return option;
        }
        return SYSTEM;
    }

    Appearance resolve(boolean systemDark) {
        return this == SYSTEM ? (systemDark ? DARK : LIGHT) : this;
    }
}
