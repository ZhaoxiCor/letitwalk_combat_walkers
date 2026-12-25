package com.combatwalkers.content;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Reflection-only bridge to Create Offroad's multi-block excavation manager.
 * Offroad is bundled inside Create Aeronautics and is optional for this mod, so
 * no class of it may be linked at class-load time. The signatures below were
 * verified against bundled Offroad 1.3.2 (dev.ryanhcode.offroad 1.3.2).
 */
final class OffroadMiningBridge {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUPPLIER_INTERFACE =
            "dev.ryanhcode.offroad.handlers.server.MultiMiningSupplier";
    private static final String MANAGER_CLASS =
            "dev.ryanhcode.offroad.handlers.server.MultiMiningServerManager";
    private static final String ADD_OR_REFRESH = "addOrRefreshPos";

    private static boolean initialised;
    private static boolean available;
    private static Class<?> supplierInterface;
    private static Method addOrRefreshPos;
    private static boolean failureLogged;

    private OffroadMiningBridge() {
    }

    private static synchronized boolean init() {
        if (initialised) {
            return available;
        }
        initialised = true;
        try {
            ClassLoader loader = OffroadMiningBridge.class.getClassLoader();
            supplierInterface = Class.forName(SUPPLIER_INTERFACE, false, loader);
            Class<?> manager = Class.forName(MANAGER_CLASS, false, loader);
            addOrRefreshPos = manager.getMethod(ADD_OR_REFRESH, net.minecraft.world.level.Level.class,
                    BlockPos.class, supplierInterface);
            available = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            available = false;
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("Create Offroad multi-mining API unavailable; powered bore mining disabled: {}",
                        e.toString());
            }
        }
        return available;
    }

    static Object createSupplier(InvocationHandler handler) {
        if (!init()) {
            return null;
        }
        try {
            return Proxy.newProxyInstance(supplierInterface.getClassLoader(),
                    new Class<?>[]{supplierInterface}, handler);
        } catch (RuntimeException | LinkageError e) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("Could not create Offroad MultiMiningSupplier proxy: {}", e.toString());
            }
            return null;
        }
    }

    /**
     * Registers or refreshes one world-space block position for excavation.
     * Offroad's own level ticker advances progress and calls back for drops.
     */
    static boolean addOrRefreshPos(ServerLevel level, BlockPos pos, Object supplier) {
        if (!init() || supplier == null) {
            return false;
        }
        try {
            Object result = addOrRefreshPos.invoke(null, level, pos, supplier);
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("Offroad multi-mining registration failed; powered bore mining disabled: {}",
                        e.toString());
            }
            return false;
        }
    }
}
