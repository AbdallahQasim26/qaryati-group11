package com.group11.qaryati.village.map;

public final class GeoDistance {
    private static final double EARTH_MEAN_RADIUS_KM = 6371.0088;

    private GeoDistance() { }

    /** Great-circle distance by the Haversine formula, assuming a spherical Earth. */
    public static double haversineKm(double fromLatitude, double fromLongitude,
            double toLatitude, double toLongitude) {
        double latitudeDelta = Math.toRadians(toLatitude - fromLatitude);
        double longitudeDelta = Math.toRadians(toLongitude - fromLongitude);
        double a = Math.pow(Math.sin(latitudeDelta / 2), 2)
                + Math.cos(Math.toRadians(fromLatitude)) * Math.cos(Math.toRadians(toLatitude))
                * Math.pow(Math.sin(longitudeDelta / 2), 2);
        // Rounding can push nearly antipodal points just above 1, which asin cannot accept.
        return 2 * EARTH_MEAN_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1, a)));
    }
}
