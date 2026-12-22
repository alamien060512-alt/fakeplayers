package dev.faketab.schedule;

/** Pure arithmetic for how many fake players should be online. */
public final class Population {
    private Population() {}

    /**
     * @param real          real players online
     * @param current       fake players online
     * @param scheduled     the scheduler's target, or -1 when the scheduler is off
     * @param floor         auto-scale floor for real + fake, 0 when off
     * @param maxPlayers    server slot count
     */
    public static int desired(int real, int current, int scheduled, int floor, int maxPlayers) {
        int desired;
        if (scheduled >= 0) {
            desired = scheduled;
        } else {
            desired = floor > 0 ? 0 : current;
        }
        if (floor > 0) desired = Math.max(desired, floor - real);
        return Math.max(0, Math.min(desired, maxPlayers - real));
    }
}
