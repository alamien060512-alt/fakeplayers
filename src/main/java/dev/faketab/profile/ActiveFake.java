package dev.faketab.profile;

import dev.faketab.model.FakeProfile;

/** A fake player that is currently "online". */
public final class ActiveFake {
    private final FakeProfile profile;
    private final long connectedAt;
    private volatile long sessionEnd;
    private volatile int ping;

    public ActiveFake(FakeProfile profile, long now, long sessionEnd) {
        this.profile = profile;
        this.connectedAt = now;
        this.sessionEnd = sessionEnd;
        this.ping = profile.basePing();
    }

    public FakeProfile profile() { return profile; }
    public long connectedAt() { return connectedAt; }
    public long sessionEnd() { return sessionEnd; }
    public void sessionEnd(long value) { sessionEnd = value; }
    public int ping() { return ping; }
    public void ping(int value) { ping = value; }
}
