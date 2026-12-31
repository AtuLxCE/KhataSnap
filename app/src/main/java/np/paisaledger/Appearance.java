package np.paisaledger;

enum Appearance {
    LIGHT("Light", R.style.AppTheme,
        new Palette(0xfff7f8f5, 0xffffffff, 0xff182c25, 0xff53665e, 0xff14523f, 0xffffffff,
            0xffe8f1eb, 0xffdce5df, 0xffa04029, 0xfffaeae3)),
    DARK("Dark", R.style.AppThemeDark,
        new Palette(0xff12191a, 0xff1b2526, 0xffeef6f1, 0xffadbfba, 0xff9ce7bd, 0xff112820,
            0xff263e36, 0xff354943, 0xffffa991, 0xff402d2b)),
    AMOLED("AMOLED", R.style.AppThemeAmoled,
        new Palette(0xff000000, 0xff0d1413, 0xfff1f8f4, 0xffa8bab4, 0xffa1efc1, 0xff071c13,
            0xff152920, 0xff263731, 0xffffa991, 0xff301c1a));

    record Palette(int page, int surface, int ink, int muted, int accent, int onAccent,
                   int tint, int border, int expense, int expenseTint) {}

    final String label;
    final int style;
    final Palette palette;

    Appearance(String label, int style, Palette palette) {
        this.label = label;
        this.style = style;
        this.palette = palette;
    }

    static Appearance from(String value) {
        for (Appearance option : values()) {
            if (option.name().equals(value)) return option;
        }
        return LIGHT;
    }
}
