package com.combatwalkers.content;

/** Server-side hook for releasing the departing pilot's direct keys. */
public interface ChairInputAccess {
    void onChairDriverLeft(boolean handingOver);
}
