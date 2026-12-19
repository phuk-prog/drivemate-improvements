package com.drivemate.app;

/** Category 11 (Q12): the choices for the car marker. The map draws the marker from the chosen id. */
final class CarIcons {
    private CarIcons() {}

    static final String[] IDS = {"arrow", "car", "hatchback", "suv"};
    static final String[] NAMES = {"Arrow", "Car", "Hatchback", "SUV"};
    static final String PREF = "car_icon";
    /** Index of the chosen icon; the map draws the car marker from it. */
    static volatile int style = 0;

    static String idFor(int index) { return IDS[Math.floorMod(index, IDS.length)]; }
    static int indexOf(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return 0;
    }
    static String next(String id) { return idFor(indexOf(id) + 1); }
}
