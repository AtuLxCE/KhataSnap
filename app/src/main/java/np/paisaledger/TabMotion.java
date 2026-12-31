package np.paisaledger;

/** Shared geometry for the dock's spring and the two-page slide. */
final class TabMotion {
    private TabMotion() {}

    static float spring(float time) {
        if (time <= 0f) return 0f;
        if (time >= 1f) return 1f;
        return (float) (1 - Math.exp(-7 * time)
            * (Math.cos(9 * time) + 7.0 / 9.0 * Math.sin(9 * time)));
    }

    static float position(float x, float left, float slotWidth, int count) {
        if (slotWidth <= 0 || count <= 1) return 0f;
        return Math.max(0f, Math.min(count - 1f, (x - left) / slotWidth - .5f));
    }

    static float incoming(float distance, float progress) {
        return distance * (1f - progress);
    }

    static float outgoing(float distance, float progress) {
        return -distance * progress;
    }
}
