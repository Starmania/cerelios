package fr.cerelios.urne;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Horloge arrêtée, que le test règle à la main. */
class HorlogeControle extends Clock {

    private volatile Instant instant;

    HorlogeControle(Instant mtn) {
        instant = mtn;
    }

    void regleHorloge(Instant mtn) {
        instant = mtn;
    }

    @Override
    public Instant instant() {
        return instant;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
