package dev.faketab.model;

import java.util.UUID;

/** Persistent identity of one fake player. Mutated only on the global region thread. */
public final class FakeProfile {
    private final UUID uuid;
    private final String name;
    private volatile String group;
    private volatile int basePing;
    private volatile String skinOwner;
    private volatile Persona persona;
    private volatile Mood mood;
    private volatile double balance;

    public FakeProfile(UUID uuid, String name, String group, int basePing, String skinOwner,
                       Persona persona, Mood mood, double balance) {
        this.uuid = uuid;
        this.name = name;
        this.group = group;
        this.basePing = basePing;
        this.skinOwner = skinOwner;
        this.persona = persona;
        this.mood = mood;
        this.balance = balance;
    }

    public UUID uuid() { return uuid; }
    public String name() { return name; }
    public String group() { return group; }
    public int basePing() { return basePing; }
    public String skinOwner() { return skinOwner; }
    public Persona persona() { return persona; }
    public Mood mood() { return mood; }
    public double balance() { return balance; }

    public void group(String value) { group = value; }
    public void basePing(int value) { basePing = value; }
    public void skinOwner(String value) { skinOwner = value; }
    public void persona(Persona value) { persona = value; }
    public void mood(Mood value) { mood = value; }
    public void balance(double value) { balance = value; }
}
