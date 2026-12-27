/*
 * SPDX-License-Identifier: Apache-2.0
 */

package sh.usaid.weather;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;

import java.util.List;
import java.util.Locale;

import sh.usaid.weather.core.WeatherModels.SavedLocation;
import sh.usaid.weather.data.WeatherNetwork;
import sh.usaid.weather.data.WeatherRepository;

/** Finds the city that the phone is in, from the last place that Android already knows. */
final class CurrentPlace {

    /** Closer than this, the forecast is the same and the city doesn't have to be looked up again. */
    private static final float MOVED_METERS = 5_000f;

    private CurrentPlace() {}

    static boolean allowedInBackground(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Returns the new place if the phone has moved and may look, or null. */
    static SavedLocation updateInBackground(Context context, WeatherRepository repo) {
        if (!allowedInBackground(context)) return null;
        Location last = lastKnown(context);
        if (last == null) return null;
        SavedLocation old = repo.getCurrentLocation();
        if (old != null) {
            float[] meters = new float[1];
            Location.distanceBetween(old.lat, old.lon, last.getLatitude(), last.getLongitude(), meters);
            if (meters[0] < MOVED_METERS) return null;
        }
        SavedLocation place = describe(context, last);
        repo.setCurrentLocation(place);
        return place;
    }

    static Location lastKnown(Context context) {
        LocationManager lm = context.getSystemService(LocationManager.class);
        if (lm == null) return null;
        Location best = null;
        for (String prov : lm.getProviders(true)) {
            try {
                Location l = lm.getLastKnownLocation(prov);
                if (l != null && (best == null || l.getTime() > best.getTime())) {
                    best = l;
                }
            } catch (SecurityException ignored) {
            }
        }
        return best;
    }

    static SavedLocation describe(Context context, Location where) {
        double lat = where.getLatitude();
        double lon = where.getLongitude();

        String city = null;
        try {
            Geocoder geo = new Geocoder(context, Locale.getDefault());
            List<Address> addrs = geo.getFromLocation(lat, lon, 1);
            if (addrs != null && !addrs.isEmpty()) {
                Address a = addrs.get(0);
                city = a.getLocality();
                if (city == null) city = a.getSubAdminArea();
                if (city == null) city = a.getAdminArea();
            }
        } catch (Exception ignored) {
        }
        // About 1 km is enough for a forecast, so the exact place stays on the phone.
        lat = Math.round(lat * 100) / 100.0;
        lon = Math.round(lon * 100) / 100.0;
        if (city == null || city.isEmpty()) {
            city = WeatherNetwork.reverseGeocodeCity(lat, lon);
        }
        if (city == null || city.isEmpty()) city = "Current location";
        return new SavedLocation("current", city, "", "", lat, lon, "auto", true);
    }
}
