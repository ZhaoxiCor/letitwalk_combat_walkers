package com.combatwalkers.iff;

public enum IffRelation {
    EXCLUDED, FRIENDLY, NEUTRAL, HOSTILE;

    public boolean canLock() {
        return this == NEUTRAL || this == HOSTILE;
    }
}
