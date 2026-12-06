package com.universalspacenav.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Optional read-only link to the Stark Arsenal addon (found by reflection, so USN never depends on it). */
final class ArsenalLink {
    static boolean ok;
    private static Field fWeapon, fAbility, fWcd, fAcd, fWcdMax, fAcdMax, fShield, fOver, fHover;
    private static final String[] WN = new String[4];
    private static final String[] AN = new String[4];
    private static boolean tried;

    private ArsenalLink() {
    }

    private static void init() {
        if (tried) return;
        tried = true;
        try {
            ClassLoader cl = ArsenalLink.class.getClassLoader();
            Class<?> cs = Class.forName("com.starkarsenal.client.ClientState", true, cl);
            fWeapon = cs.getField("weapon");
            fAbility = cs.getField("ability");
            fWcd = cs.getField("wcd");
            fAcd = cs.getField("acd");
            fWcdMax = cs.getField("wcdMax");
            fAcdMax = cs.getField("acdMax");
            fShield = cs.getField("shield");
            fOver = cs.getField("overdrive");
            fHover = cs.getField("hover");
            Class<?> wc = Class.forName("com.starkarsenal.Weapon", true, cl);
            Class<?> ac = Class.forName("com.starkarsenal.Ability", true, cl);
            Method wo = wc.getMethod("of", int.class);
            Method ao = ac.getMethod("of", int.class);
            for (int i = 0; i < 4; i++) {
                WN[i] = (String) wc.getField("label").get(wo.invoke(null, i));
                AN[i] = (String) ac.getField("label").get(ao.invoke(null, i));
            }
            ok = true;
        } catch (Throwable t) {
            ok = false;
        }
    }

    static boolean available() {
        init();
        return ok;
    }

    private static int i(Field f) {
        try {
            return f.getInt(null);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int[] arr(Field f) {
        try {
            return (int[]) f.get(null);
        } catch (Throwable t) {
            return new int[4];
        }
    }

    static String weapon() {
        return WN[Math.floorMod(i(fWeapon), 4)];
    }

    static String ability() {
        return AN[Math.floorMod(i(fAbility), 4)];
    }

    static int weaponCd() {
        return arr(fWcd)[Math.floorMod(i(fWeapon), 4)];
    }

    static int abilityCd() {
        return arr(fAcd)[Math.floorMod(i(fAbility), 4)];
    }

    static int shield() {
        return i(fShield);
    }

    static int overdrive() {
        return i(fOver);
    }

    static boolean hover() {
        try {
            return fHover.getBoolean(null);
        } catch (Throwable t) {
            return false;
        }
    }
}
