package com.trailnav.offline.data.model

data class RegionSubdivision(
    val id: String,
    val name: String,
    val countryCode: String,
    val minLon: Double,
    val minLat: Double,
    val maxLon: Double,
    val maxLat: Double,
    val defaultZoom: Int = 9
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLon: Double get() = (minLon + maxLon) / 2.0
}

data class CountryRegionGroup(
    val code: String,
    val name: String,
    val subdivisionLabel: String, // e.g. "Province / Territory", "State", "Region"
    val subdivisions: List<RegionSubdivision>
)

enum class RegionDetailLevel(val label: String, val targetMaxZoom: Int) {
    COMPACT("Compact (z0-z9)", 9),
    STANDARD("Trail (z0-z10)", 10),
    DETAILED("Detailed (z0-z11)", 11),
    BACKCOUNTRY("Backcountry (z0-z14)", 14)
}

object RegionCatalog {

    val countries: List<CountryRegionGroup> = listOf(
        CountryRegionGroup(
            code = "CA",
            name = "Canada",
            subdivisionLabel = "Province / Territory",
            subdivisions = listOf(
                RegionSubdivision("ca_ab", "Alberta", "CA", -120.0, 49.0, -110.0, 60.0, 8),
                RegionSubdivision("ca_bc", "British Columbia", "CA", -139.06, 48.3, -114.05, 60.0, 8),
                RegionSubdivision("ca_mb", "Manitoba", "CA", -102.0, 49.0, -88.9, 60.0, 8),
                RegionSubdivision("ca_nb", "New Brunswick", "CA", -69.05, 44.6, -63.77, 48.07, 9),
                RegionSubdivision("ca_nl", "Newfoundland and Labrador", "CA", -67.8, 46.6, -52.6, 60.4, 8),
                RegionSubdivision("ca_nt", "Northwest Territories", "CA", -136.5, 60.0, -102.0, 74.0, 7),
                RegionSubdivision("ca_ns", "Nova Scotia", "CA", -66.4, 43.4, -59.7, 47.1, 9),
                RegionSubdivision("ca_nu", "Nunavut", "CA", -120.0, 56.0, -61.0, 78.0, 6),
                RegionSubdivision("ca_on", "Ontario", "CA", -95.15, 41.68, -74.32, 56.86, 8),
                RegionSubdivision("ca_pe", "Prince Edward Island", "CA", -64.45, 45.95, -61.95, 47.08, 10),
                RegionSubdivision("ca_qc", "Quebec", "CA", -79.76, 44.99, -57.1, 62.58, 8),
                RegionSubdivision("ca_sk", "Saskatchewan", "CA", -110.0, 49.0, -101.36, 60.0, 8),
                RegionSubdivision("ca_yt", "Yukon", "CA", -141.0, 60.0, -123.8, 69.65, 8)
            )
        ),
        CountryRegionGroup(
            code = "US",
            name = "United States",
            subdivisionLabel = "State / Territory",
            subdivisions = listOf(
                RegionSubdivision("us_al", "Alabama", "US", -88.47, 30.14, -84.89, 35.01, 9),
                RegionSubdivision("us_ak", "Alaska", "US", -168.0, 54.0, -130.0, 71.4, 7),
                RegionSubdivision("us_az", "Arizona", "US", -114.82, 31.33, -109.04, 37.0, 8),
                RegionSubdivision("us_ar", "Arkansas", "US", -94.62, 33.0, -89.64, 36.5, 9),
                RegionSubdivision("us_ca", "California", "US", -124.48, 32.53, -114.13, 42.01, 8),
                RegionSubdivision("us_co", "Colorado", "US", -109.06, 36.99, -102.04, 41.0, 9),
                RegionSubdivision("us_ct", "Connecticut", "US", -73.73, 40.98, -71.79, 42.05, 10),
                RegionSubdivision("us_de", "Delaware", "US", -75.79, 38.45, -75.05, 39.84, 10),
                RegionSubdivision("us_dc", "District of Columbia", "US", -77.12, 38.79, -76.91, 39.0, 11),
                RegionSubdivision("us_fl", "Florida", "US", -87.63, 24.4, -80.03, 31.0, 8),
                RegionSubdivision("us_ga", "Georgia", "US", -85.61, 30.36, -80.84, 35.0, 9),
                RegionSubdivision("us_hi", "Hawaii", "US", -160.25, 18.91, -154.81, 22.24, 9),
                RegionSubdivision("us_id", "Idaho", "US", -117.24, 41.99, -111.04, 49.0, 8),
                RegionSubdivision("us_il", "Illinois", "US", -91.51, 36.97, -87.49, 42.51, 9),
                RegionSubdivision("us_in", "Indiana", "US", -88.1, 37.77, -84.78, 41.76, 9),
                RegionSubdivision("us_ia", "Iowa", "US", -96.64, 40.38, -90.14, 43.5, 9),
                RegionSubdivision("us_ks", "Kansas", "US", -102.05, 36.99, -94.59, 40.0, 9),
                RegionSubdivision("us_ky", "Kentucky", "US", -89.57, 36.5, -81.96, 39.15, 9),
                RegionSubdivision("us_la", "Louisiana", "US", -94.04, 28.93, -88.82, 33.02, 9),
                RegionSubdivision("us_me", "Maine", "US", -71.08, 42.98, -66.95, 47.46, 9),
                RegionSubdivision("us_md", "Maryland", "US", -79.49, 37.91, -75.05, 39.72, 9),
                RegionSubdivision("us_ma", "Massachusetts", "US", -73.51, 41.24, -69.93, 42.89, 10),
                RegionSubdivision("us_mi", "Michigan", "US", -90.42, 41.7, -82.41, 48.24, 8),
                RegionSubdivision("us_mn", "Minnesota", "US", -97.24, 43.5, -89.49, 49.38, 8),
                RegionSubdivision("us_ms", "Mississippi", "US", -91.66, 30.17, -88.1, 35.0, 9),
                RegionSubdivision("us_mo", "Missouri", "US", -95.77, 35.99, -89.1, 40.61, 9),
                RegionSubdivision("us_mt", "Montana", "US", -116.05, 44.36, -104.04, 49.0, 8),
                RegionSubdivision("us_ne", "Nebraska", "US", -104.05, 40.0, -95.31, 43.0, 8),
                RegionSubdivision("us_nv", "Nevada", "US", -120.01, 35.0, -114.04, 42.0, 8),
                RegionSubdivision("us_nh", "New Hampshire", "US", -72.56, 42.7, -70.61, 45.31, 10),
                RegionSubdivision("us_nj", "New Jersey", "US", -75.56, 38.93, -73.89, 41.36, 10),
                RegionSubdivision("us_nm", "New Mexico", "US", -109.05, 31.33, -103.0, 37.0, 8),
                RegionSubdivision("us_ny", "New York", "US", -79.76, 40.5, -71.86, 45.02, 9),
                RegionSubdivision("us_nc", "North Carolina", "US", -84.32, 33.84, -75.46, 36.59, 9),
                RegionSubdivision("us_nd", "North Dakota", "US", -104.05, 45.94, -96.55, 49.0, 8),
                RegionSubdivision("us_oh", "Ohio", "US", -84.82, 38.4, -80.52, 41.98, 9),
                RegionSubdivision("us_ok", "Oklahoma", "US", -103.0, 33.62, -94.43, 37.0, 8),
                RegionSubdivision("us_or", "Oregon", "US", -124.57, 41.99, -116.46, 46.29, 8),
                RegionSubdivision("us_pa", "Pennsylvania", "US", -80.52, 39.72, -74.69, 42.27, 9),
                RegionSubdivision("us_pr", "Puerto Rico", "US", -67.3, 17.9, -65.2, 18.55, 10),
                RegionSubdivision("us_ri", "Rhode Island", "US", -71.91, 41.15, -71.12, 42.02, 10),
                RegionSubdivision("us_sc", "South Carolina", "US", -83.35, 32.03, -78.54, 35.22, 9),
                RegionSubdivision("us_sd", "South Dakota", "US", -104.06, 42.48, -96.44, 45.95, 8),
                RegionSubdivision("us_tn", "Tennessee", "US", -90.31, 34.98, -81.65, 36.68, 9),
                RegionSubdivision("us_tx", "Texas", "US", -106.65, 25.84, -93.51, 36.5, 8),
                RegionSubdivision("us_ut", "Utah", "US", -114.05, 37.0, -109.04, 42.0, 8),
                RegionSubdivision("us_vt", "Vermont", "US", -73.44, 42.73, -71.46, 45.02, 10),
                RegionSubdivision("us_va", "Virginia", "US", -83.68, 36.54, -75.24, 39.47, 9),
                RegionSubdivision("us_wa", "Washington", "US", -124.79, 45.54, -116.92, 49.0, 9),
                RegionSubdivision("us_wv", "West Virginia", "US", -82.64, 37.2, -77.72, 40.64, 9),
                RegionSubdivision("us_wi", "Wisconsin", "US", -92.89, 42.49, -86.25, 47.08, 9),
                RegionSubdivision("us_wy", "Wyoming", "US", -111.06, 40.99, -104.05, 45.01, 8)
            )
        ),
        CountryRegionGroup(
            code = "UK",
            name = "United Kingdom",
            subdivisionLabel = "Nation / Region",
            subdivisions = listOf(
                RegionSubdivision("uk_eng", "England", "UK", -5.72, 49.96, 1.77, 55.81, 9),
                RegionSubdivision("uk_sct", "Scotland", "UK", -7.7, 54.63, -0.7, 60.86, 9),
                RegionSubdivision("uk_wls", "Wales", "UK", -5.35, 51.38, -2.65, 53.44, 9),
                RegionSubdivision("uk_nir", "Northern Ireland", "UK", -8.18, 54.02, -5.43, 55.31, 10)
            )
        ),
        CountryRegionGroup(
            code = "AU",
            name = "Australia",
            subdivisionLabel = "State / Territory",
            subdivisions = listOf(
                RegionSubdivision("au_nsw", "New South Wales", "AU", 140.99, -37.51, 153.64, -28.16, 8),
                RegionSubdivision("au_vic", "Victoria", "AU", 140.96, -39.16, 149.98, -33.98, 9),
                RegionSubdivision("au_qld", "Queensland", "AU", 138.0, -29.18, 153.55, -10.68, 7),
                RegionSubdivision("au_wa", "Western Australia", "AU", 112.92, -35.13, 129.0, -13.74, 7),
                RegionSubdivision("au_sa", "South Australia", "AU", 129.0, -38.06, 141.0, -26.0, 8),
                RegionSubdivision("au_tas", "Tasmania", "AU", 144.6, -43.65, 148.5, -40.6, 9),
                RegionSubdivision("au_act", "Australian Capital Territory", "AU", 148.76, -35.92, 149.4, -35.12, 10),
                RegionSubdivision("au_nt", "Northern Territory", "AU", 129.0, -26.0, 138.0, -10.97, 7)
            )
        ),
        CountryRegionGroup(
            code = "FR",
            name = "France",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("fr_ara", "Auvergne-Rhone-Alpes", "FR", 2.06, 44.12, 7.19, 46.8, 9),
                RegionSubdivision("fr_paca", "Provence-Alpes-Cote d'Azur", "FR", 4.23, 42.98, 7.72, 45.13, 9),
                RegionSubdivision("fr_occ", "Occitanie", "FR", -0.33, 42.33, 4.85, 45.05, 9),
                RegionSubdivision("fr_naq", "Nouvelle-Aquitaine", "FR", -1.79, 42.78, 2.61, 47.18, 9),
                RegionSubdivision("fr_idf", "Ile-de-France", "FR", 1.45, 48.12, 3.56, 49.24, 10),
                RegionSubdivision("fr_bre", "Bretagne", "FR", -5.14, 47.28, -1.02, 48.9, 9),
                RegionSubdivision("fr_cor", "Corse", "FR", 8.53, 41.33, 9.56, 43.03, 10)
            )
        ),
        CountryRegionGroup(
            code = "DE",
            name = "Germany",
            subdivisionLabel = "State (Bundesland)",
            subdivisions = listOf(
                RegionSubdivision("de_by", "Bavaria (Bayern)", "DE", 8.98, 47.27, 13.84, 50.56, 9),
                RegionSubdivision("de_bw", "Baden-Wuerttemberg", "DE", 7.51, 47.53, 10.49, 49.79, 9),
                RegionSubdivision("de_nw", "North Rhine-Westphalia", "DE", 5.87, 50.32, 9.46, 52.53, 9),
                RegionSubdivision("de_he", "Hesse (Hessen)", "DE", 7.77, 49.39, 10.24, 51.66, 9),
                RegionSubdivision("de_ni", "Lower Saxony", "DE", 6.65, 51.3, 11.6, 53.89, 9),
                RegionSubdivision("de_sn", "Saxony (Sachsen)", "DE", 11.87, 50.17, 15.04, 51.68, 9),
                RegionSubdivision("de_be", "Berlin & Brandenburg", "DE", 11.27, 51.36, 14.77, 53.56, 9)
            )
        ),
        CountryRegionGroup(
            code = "CH",
            name = "Switzerland",
            subdivisionLabel = "Canton / Region",
            subdivisions = listOf(
                RegionSubdivision("ch_gr", "Graubuenden", "CH", 8.65, 46.17, 10.49, 47.07, 10),
                RegionSubdivision("ch_vs", "Valais", "CH", 6.77, 45.86, 8.48, 46.66, 10),
                RegionSubdivision("ch_be", "Bern", "CH", 6.86, 46.33, 8.46, 47.34, 10),
                RegionSubdivision("ch_vd", "Vaud", "CH", 6.06, 46.19, 7.25, 46.98, 10),
                RegionSubdivision("ch_ti", "Ticino", "CH", 8.38, 45.82, 9.16, 46.63, 10),
                RegionSubdivision("ch_zh", "Zurich", "CH", 8.36, 47.16, 8.98, 47.69, 10)
            )
        ),
        CountryRegionGroup(
            code = "IT",
            name = "Italy",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("it_taa", "Trentino-Alto Adige (Dolomites)", "IT", 10.38, 45.67, 12.48, 47.09, 10),
                RegionSubdivision("it_tos", "Tuscany (Toscana)", "IT", 9.69, 42.24, 12.37, 44.47, 9),
                RegionSubdivision("it_lom", "Lombardy", "IT", 8.5, 44.68, 11.43, 46.64, 9),
                RegionSubdivision("it_pie", "Piedmont", "IT", 6.63, 44.06, 9.21, 46.46, 9),
                RegionSubdivision("it_ven", "Veneto", "IT", 10.62, 44.79, 13.1, 46.68, 9),
                RegionSubdivision("it_sar", "Sardinia", "IT", 8.13, 38.86, 9.83, 41.31, 9),
                RegionSubdivision("it_sic", "Sicily", "IT", 12.43, 36.65, 15.65, 38.31, 9)
            )
        ),
        CountryRegionGroup(
            code = "NO",
            name = "Norway",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("no_west", "Western Norway (Fjords)", "NO", 4.6, 58.8, 8.6, 62.9, 9),
                RegionSubdivision("no_east", "Eastern Norway", "NO", 7.4, 58.9, 12.8, 62.6, 9),
                RegionSubdivision("no_trond", "Trondelag", "NO", 8.2, 62.4, 14.3, 65.2, 9),
                RegionSubdivision("no_north", "Northern Norway (Lofoten / Troms)", "NO", 11.8, 65.0, 26.5, 70.8, 8)
            )
        ),
        CountryRegionGroup(
            code = "NZ",
            name = "New Zealand",
            subdivisionLabel = "Island",
            subdivisions = listOf(
                RegionSubdivision("nz_north", "North Island", "NZ", 172.6, -41.65, 178.6, -34.35, 9),
                RegionSubdivision("nz_south", "South Island", "NZ", 166.4, -47.3, 174.4, -40.5, 9)
            )
        ),
        CountryRegionGroup(
            code = "MX",
            name = "Mexico",
            subdivisionLabel = "State",
            subdivisions = listOf(
                RegionSubdivision("mx_bc", "Baja California", "MX", -117.13, 28.0, -112.76, 32.72, 9),
                RegionSubdivision("mx_bcs", "Baja California Sur", "MX", -115.08, 22.87, -109.41, 28.0, 9),
                RegionSubdivision("mx_chih", "Chihuahua", "MX", -109.08, 25.56, -103.31, 31.78, 8),
                RegionSubdivision("mx_jal", "Jalisco", "MX", -105.69, 18.93, -101.51, 22.75, 9),
                RegionSubdivision("mx_oax", "Oaxaca", "MX", -98.56, 15.65, -93.87, 18.67, 9),
                RegionSubdivision("mx_qroo", "Quintana Roo", "MX", -89.3, 17.89, -86.71, 21.61, 9)
            )
        ),
        CountryRegionGroup(
            code = "JP",
            name = "Japan",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("jp_hok", "Hokkaido", "JP", 139.3, 41.35, 145.82, 45.55, 9),
                RegionSubdivision("jp_kanto", "Kanto (Tokyo / Alps)", "JP", 138.4, 34.9, 140.9, 37.1, 10),
                RegionSubdivision("jp_chubu", "Chubu (Japanese Alps)", "JP", 136.0, 34.5, 139.2, 37.9, 9),
                RegionSubdivision("jp_kansai", "Kansai (Kyoto / Osaka)", "JP", 134.2, 33.4, 136.9, 35.8, 10),
                RegionSubdivision("jp_kyushu", "Kyushu", "JP", 129.4, 30.9, 132.1, 34.0, 9)
            )
        )
    )
}
