package com.combatwalkers.firecontrol.model;

/**
 * Categories understood by crosshair-assisted aiming. The kind is kept
 * separate from the UUID so a SableLife creature id can never collide with a
 * vanilla entity or combat walker id.
 */
public enum AssistTargetKind {
    LIVING,
    PLAYER,
    COMBAT_WALKER,
    SABLELIFE,
    SABLE
}
