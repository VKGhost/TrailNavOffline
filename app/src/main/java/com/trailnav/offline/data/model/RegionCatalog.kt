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

    private fun wholeCountry(
        code: String,
        name: String,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        zoom: Int = 9
    ): CountryRegionGroup {
        val id = "${code.lowercase()}_all"
        return CountryRegionGroup(
            code = code,
            name = name,
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision(id, "$name (Full Country)", code, minLon, minLat, maxLon, maxLat, zoom)
            )
        )
    }

    /**
     * Global catalog of countries and regional bounding boxes supported by the in-app
     * Protomaps OpenStreetMap offline vector map extractor.
     */
    val countries: List<CountryRegionGroup> = listOf(
        // --- A ---
        wholeCountry("AF", "Afghanistan", 60.48, 29.38, 74.89, 38.49, 8),
        wholeCountry("AL", "Albania", 19.26, 39.64, 21.06, 42.66, 9),
        wholeCountry("DZ", "Algeria", -8.67, 18.96, 11.98, 37.09, 7),
        wholeCountry("AD", "Andorra", 1.41, 42.43, 1.79, 42.66, 11),
        wholeCountry("AO", "Angola", 11.67, -18.04, 24.08, -4.38, 7),
        wholeCountry("AG", "Antigua and Barbuda", -61.91, 16.98, -61.67, 17.73, 11),
        CountryRegionGroup(
            code = "AR",
            name = "Argentina",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("ar_north", "Northern Argentina (Andes / Salta)", "AR", -68.6, -29.0, -53.6, -21.78, 7),
                RegionSubdivision("ar_central", "Central Argentina (Buenos Aires / Mendoza)", "AR", -70.6, -39.0, -56.6, -29.0, 7),
                RegionSubdivision("ar_patagonia", "Patagonia & Tierra del Fuego", "AR", -73.57, -55.06, -62.0, -39.0, 7)
            )
        ),
        wholeCountry("AM", "Armenia", 43.45, 38.84, 46.63, 41.30, 9),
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
            code = "AT",
            name = "Austria",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("at_all", "Austria (Full Country)", "AT", 9.53, 46.37, 17.16, 49.02, 9),
                RegionSubdivision("at_west", "Tyrol & Vorarlberg (Alps)", "AT", 9.53, 46.65, 12.96, 47.75, 10),
                RegionSubdivision("at_central", "Salzburg, Carinthia & Styria", "AT", 12.08, 46.37, 16.20, 48.02, 9),
                RegionSubdivision("at_east", "Vienna, Upper & Lower Austria", "AT", 12.75, 47.42, 17.16, 49.02, 9)
            )
        ),
        wholeCountry("AZ", "Azerbaijan", 44.76, 38.39, 50.37, 41.91, 9),

        // --- B ---
        wholeCountry("BS", "Bahamas", -79.00, 20.91, -72.71, 27.26, 9),
        wholeCountry("BH", "Bahrain", 50.37, 25.57, 50.82, 26.35, 11),
        wholeCountry("BD", "Bangladesh", 88.01, 20.74, 92.67, 26.63, 9),
        wholeCountry("BB", "Barbados", -59.65, 13.04, -59.42, 13.34, 11),
        wholeCountry("BY", "Belarus", 23.18, 51.26, 32.78, 56.17, 8),
        wholeCountry("BE", "Belgium", 2.54, 49.50, 6.41, 51.51, 9),
        wholeCountry("BZ", "Belize", -89.22, 15.89, -87.48, 18.50, 9),
        wholeCountry("BJ", "Benin", 0.77, 6.23, 3.85, 12.42, 9),
        wholeCountry("BT", "Bhutan", 88.75, 26.70, 92.13, 28.32, 9),
        wholeCountry("BO", "Bolivia", -69.64, -22.90, -57.45, -9.67, 7),
        wholeCountry("BA", "Bosnia and Herzegovina", 15.73, 42.56, 19.62, 45.28, 9),
        wholeCountry("BW", "Botswana", 19.99, -26.91, 29.37, -17.78, 8),
        CountryRegionGroup(
            code = "BR",
            name = "Brazil",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("br_south", "South Brazil (Parana / Santa Catarina / RS)", "BR", -57.65, -33.75, -48.0, -22.5, 8),
                RegionSubdivision("br_southeast", "Southeast Brazil (Sao Paulo / Rio / Minas)", "BR", -53.1, -25.3, -39.6, -14.2, 8),
                RegionSubdivision("br_central", "Central-West Brazil (Pantanal / Brasilia)", "BR", -61.6, -24.1, -45.9, -7.3, 7),
                RegionSubdivision("br_northeast", "Northeast Brazil (Bahia / Ceara)", "BR", -48.7, -18.35, -34.79, -1.0, 7),
                RegionSubdivision("br_north", "North Brazil (Amazonas / Para)", "BR", -73.99, -13.7, -46.0, 5.27, 6)
            )
        ),
        wholeCountry("BN", "Brunei", 114.07, 4.00, 115.36, 5.05, 10),
        wholeCountry("BG", "Bulgaria", 22.36, 41.24, 28.61, 44.22, 9),
        wholeCountry("BF", "Burkina Faso", -5.52, 9.40, 2.41, 15.08, 8),
        wholeCountry("BI", "Burundi", 29.00, -4.47, 30.85, -2.31, 10),

        // --- C ---
        wholeCountry("CV", "Cabo Verde", -25.36, 14.80, -22.66, 17.20, 10),
        wholeCountry("KH", "Cambodia", 102.33, 10.41, 107.63, 14.69, 9),
        wholeCountry("CM", "Cameroon", 8.49, 1.65, 16.19, 13.08, 8),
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
        wholeCountry("CF", "Central African Republic", 14.42, 2.22, 27.46, 11.01, 7),
        wholeCountry("TD", "Chad", 13.47, 7.44, 24.00, 23.45, 7),
        CountryRegionGroup(
            code = "CL",
            name = "Chile",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("cl_north", "Northern Chile (Atacama)", "CL", -71.6, -30.0, -66.9, -17.5, 8),
                RegionSubdivision("cl_central", "Central Chile (Santiago / Lakes)", "CL", -74.0, -42.0, -69.5, -30.0, 8),
                RegionSubdivision("cl_south", "Southern Chile (Patagonia)", "CL", -75.65, -55.98, -66.4, -42.0, 7)
            )
        ),
        CountryRegionGroup(
            code = "CN",
            name = "China",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("cn_east", "East China (Shanghai / Beijing)", "CN", 113.0, 27.0, 123.0, 41.5, 7),
                RegionSubdivision("cn_south", "South China (Guangdong / Yunnan)", "CN", 97.5, 18.2, 117.5, 29.0, 7),
                RegionSubdivision("cn_west", "West China (Sichuan / Tibet / Xinjiang)", "CN", 73.5, 26.0, 108.5, 49.2, 6),
                RegionSubdivision("cn_northeast", "Northeast China", "CN", 118.0, 38.5, 135.1, 53.6, 7)
            )
        ),
        wholeCountry("CO", "Colombia", -79.00, -4.23, -66.85, 12.46, 7),
        wholeCountry("KM", "Comoros", 43.22, -12.42, 44.54, -11.36, 10),
        wholeCountry("CG", "Congo (Republic)", 11.15, -5.03, 18.65, 3.71, 8),
        wholeCountry("CD", "Congo (DR)", 12.20, -13.46, 31.31, 5.39, 6),
        wholeCountry("CR", "Costa Rica", -85.95, 8.03, -82.55, 11.22, 9),
        wholeCountry("CI", "Cote d'Ivoire", -8.60, 4.36, -2.49, 10.74, 8),
        wholeCountry("HR", "Croatia", 13.49, 42.39, 19.45, 46.55, 9),
        wholeCountry("CU", "Cuba", -84.95, 19.83, -74.13, 23.28, 8),
        wholeCountry("CY", "Cyprus", 32.27, 34.63, 34.60, 35.70, 10),
        wholeCountry("CZ", "Czechia", 12.09, 48.55, 18.86, 51.06, 9),

        // --- D ---
        wholeCountry("DK", "Denmark", 8.07, 54.56, 15.19, 57.75, 9),
        wholeCountry("DJ", "Djibouti", 41.77, 10.91, 43.42, 12.71, 10),
        wholeCountry("DM", "Dominica", -61.48, 15.20, -61.24, 15.64, 11),
        wholeCountry("DO", "Dominican Republic", -72.01, 17.54, -68.32, 19.93, 9),

        // --- E ---
        wholeCountry("EC", "Ecuador", -81.08, -5.01, -75.19, 1.44, 8),
        wholeCountry("EG", "Egypt", 24.70, 22.00, 36.89, 31.67, 7),
        wholeCountry("SV", "El Salvador", -90.13, 13.15, -87.69, 14.45, 10),
        wholeCountry("GQ", "Equatorial Guinea", 8.42, -1.47, 11.34, 3.79, 9),
        wholeCountry("ER", "Eritrea", 36.44, 12.36, 43.14, 18.00, 8),
        wholeCountry("EE", "Estonia", 21.77, 57.52, 28.21, 59.68, 9),
        wholeCountry("SZ", "Eswatini", 30.79, -27.32, 32.14, -25.72, 10),
        wholeCountry("ET", "Ethiopia", 33.00, 3.40, 47.99, 14.89, 7),

        // --- F ---
        wholeCountry("FJ", "Fiji", 177.12, -19.16, 179.99, -16.12, 9),
        CountryRegionGroup(
            code = "FI",
            name = "Finland",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("fi_south", "Southern Finland (Helsinki / Lakelands)", "FI", 19.5, 59.8, 31.59, 63.5, 8),
                RegionSubdivision("fi_central", "Central Finland (Oulu / Kainuu)", "FI", 21.0, 63.5, 30.5, 66.5, 8),
                RegionSubdivision("fi_lapland", "Lapland (Northern Finland)", "FI", 20.55, 66.0, 30.0, 70.09, 8)
            )
        ),
        CountryRegionGroup(
            code = "FR",
            name = "France",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("fr_ara", "Auvergne-Rhone-Alpes", "FR", 2.06, 44.12, 7.19, 46.8, 9),
                RegionSubdivision("fr_bfc", "Bourgogne-Franche-Comte", "FR", 2.84, 46.15, 7.14, 48.40, 9),
                RegionSubdivision("fr_bre", "Bretagne", "FR", -5.14, 47.28, -1.02, 48.9, 9),
                RegionSubdivision("fr_cvl", "Centre-Val de Loire", "FR", 0.05, 46.35, 3.13, 48.94, 9),
                RegionSubdivision("fr_cor", "Corse", "FR", 8.53, 41.33, 9.56, 43.03, 10),
                RegionSubdivision("fr_ges", "Grand Est", "FR", 3.38, 47.42, 8.23, 50.17, 9),
                RegionSubdivision("fr_hdf", "Hauts-de-France", "FR", 1.38, 48.84, 4.26, 51.09, 9),
                RegionSubdivision("fr_idf", "Ile-de-France", "FR", 1.45, 48.12, 3.56, 49.24, 10),
                RegionSubdivision("fr_nor", "Normandie", "FR", -1.95, 48.18, 1.80, 50.12, 9),
                RegionSubdivision("fr_naq", "Nouvelle-Aquitaine", "FR", -1.79, 42.78, 2.61, 47.18, 9),
                RegionSubdivision("fr_occ", "Occitanie", "FR", -0.33, 42.33, 4.85, 45.05, 9),
                RegionSubdivision("fr_pdl", "Pays de la Loire", "FR", -2.56, 46.27, 0.92, 48.57, 9),
                RegionSubdivision("fr_paca", "Provence-Alpes-Cote d'Azur", "FR", 4.23, 42.98, 7.72, 45.13, 9)
            )
        ),

        // --- G ---
        wholeCountry("GA", "Gabon", 8.70, -3.98, 14.50, 2.32, 8),
        wholeCountry("GM", "Gambia", -16.82, 13.06, -13.80, 13.83, 10),
        wholeCountry("GE", "Georgia", 40.01, 41.05, 46.72, 43.59, 9),
        CountryRegionGroup(
            code = "DE",
            name = "Germany",
            subdivisionLabel = "State (Bundesland)",
            subdivisions = listOf(
                RegionSubdivision("de_bw", "Baden-Wuerttemberg", "DE", 7.51, 47.53, 10.49, 49.79, 9),
                RegionSubdivision("de_by", "Bavaria (Bayern)", "DE", 8.98, 47.27, 13.84, 50.56, 9),
                RegionSubdivision("de_be", "Berlin & Brandenburg", "DE", 11.27, 51.36, 14.77, 53.56, 9),
                RegionSubdivision("de_he", "Hesse (Hessen)", "DE", 7.77, 49.39, 10.24, 51.66, 9),
                RegionSubdivision("de_ni", "Lower Saxony & Bremen", "DE", 6.65, 51.3, 11.6, 53.89, 9),
                RegionSubdivision("de_mv", "Mecklenburg-Vorpommern", "DE", 10.59, 53.11, 14.41, 54.69, 9),
                RegionSubdivision("de_nw", "North Rhine-Westphalia", "DE", 5.87, 50.32, 9.46, 52.53, 9),
                RegionSubdivision("de_rp", "Rhineland-Palatinate & Saarland", "DE", 6.11, 48.97, 8.51, 50.94, 9),
                RegionSubdivision("de_sn", "Saxony (Sachsen)", "DE", 11.87, 50.17, 15.04, 51.68, 9),
                RegionSubdivision("de_st", "Saxony-Anhalt", "DE", 10.56, 50.94, 13.19, 53.04, 9),
                RegionSubdivision("de_sh", "Schleswig-Holstein & Hamburg", "DE", 8.30, 53.36, 11.31, 55.06, 9),
                RegionSubdivision("de_th", "Thuringia (Thueringen)", "DE", 9.88, 50.20, 12.65, 51.65, 9)
            )
        ),
        wholeCountry("GH", "Ghana", -3.26, 4.74, 1.19, 11.17, 8),
        CountryRegionGroup(
            code = "GR",
            name = "Greece",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("gr_all", "Greece (Full Country)", "GR", 19.37, 34.80, 28.25, 41.75, 8),
                RegionSubdivision("gr_mainland", "Mainland Greece & Peloponnese", "GR", 19.37, 36.38, 26.60, 41.75, 9),
                RegionSubdivision("gr_crete", "Crete & Aegean Islands", "GR", 23.40, 34.80, 28.25, 37.80, 9)
            )
        ),
        wholeCountry("GL", "Greenland", -73.0, 59.78, -11.3, 83.63, 5),
        wholeCountry("GD", "Grenada", -61.80, 11.98, -61.37, 12.53, 11),
        wholeCountry("GT", "Guatemala", -92.23, 13.74, -88.22, 17.82, 9),
        wholeCountry("GN", "Guinea", -15.08, 7.19, -7.64, 12.68, 8),
        wholeCountry("GW", "Guinea-Bissau", -16.71, 10.87, -13.64, 12.68, 9),
        wholeCountry("GY", "Guyana", -61.39, 1.17, -56.48, 8.55, 8),

        // --- H ---
        wholeCountry("HT", "Haiti", -74.48, 18.02, -71.62, 20.09, 9),
        wholeCountry("HN", "Honduras", -89.35, 12.98, -83.13, 16.51, 9),
        wholeCountry("HK", "Hong Kong", 113.84, 22.15, 114.44, 22.56, 11),
        wholeCountry("HU", "Hungary", 16.11, 45.74, 22.90, 48.59, 9),

        // --- I ---
        wholeCountry("IS", "Iceland", -24.55, 63.30, -13.49, 66.57, 8),
        CountryRegionGroup(
            code = "IN",
            name = "India",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("in_north", "North India & Himalayas (Ladakh / HP / Delhi)", "IN", 72.5, 27.0, 81.5, 35.5, 7),
                RegionSubdivision("in_west", "West India (Rajasthan / Maharashtra / Goa)", "IN", 68.18, 14.8, 78.5, 30.2, 7),
                RegionSubdivision("in_south", "South India (Kerala / Karnataka / Tamil Nadu)", "IN", 74.0, 8.07, 84.8, 19.8, 7),
                RegionSubdivision("in_east", "East & Northeast India", "IN", 81.5, 19.0, 97.4, 29.5, 7)
            )
        ),
        CountryRegionGroup(
            code = "ID",
            name = "Indonesia",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("id_sumatra", "Sumatra", "ID", 95.2, -6.0, 106.2, 5.9, 7),
                RegionSubdivision("id_java_bali", "Java, Bali & Lombok", "ID", 105.1, -9.0, 117.0, -5.8, 8),
                RegionSubdivision("id_kalimantan", "Kalimantan (Borneo)", "ID", 108.8, -4.3, 119.0, 4.4, 7),
                RegionSubdivision("id_sulawesi", "Sulawesi & Maluku", "ID", 118.7, -6.0, 131.0, 2.5, 7),
                RegionSubdivision("id_papua", "Papua", "ID", 130.0, -9.2, 141.0, -0.5, 7)
            )
        ),
        wholeCountry("IR", "Iran", 44.03, 25.06, 63.33, 39.78, 7),
        wholeCountry("IQ", "Iraq", 38.79, 29.07, 48.57, 37.38, 8),
        wholeCountry("IE", "Ireland", -10.48, 51.42, -5.99, 55.39, 9),
        wholeCountry("IL", "Israel", 34.27, 29.49, 35.89, 33.34, 9),
        CountryRegionGroup(
            code = "IT",
            name = "Italy",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("it_taa", "Trentino-Alto Adige (Dolomites)", "IT", 10.38, 45.67, 12.48, 47.09, 10),
                RegionSubdivision("it_pie", "Piedmont & Valle d'Aosta", "IT", 6.63, 44.06, 9.21, 46.46, 9),
                RegionSubdivision("it_lom", "Lombardy", "IT", 8.5, 44.68, 11.43, 46.64, 9),
                RegionSubdivision("it_ven", "Veneto & Friuli", "IT", 10.62, 44.79, 13.92, 46.68, 9),
                RegionSubdivision("it_emr", "Emilia-Romagna & Liguria", "IT", 7.50, 43.77, 12.76, 45.14, 9),
                RegionSubdivision("it_tos", "Tuscany (Toscana)", "IT", 9.69, 42.24, 12.37, 44.47, 9),
                RegionSubdivision("it_laz", "Lazio, Umbria & Abruzzo", "IT", 11.44, 41.20, 14.78, 43.62, 9),
                RegionSubdivision("it_south", "Southern Italy (Campania / Puglia / Calabria)", "IT", 13.76, 37.92, 18.52, 41.93, 9),
                RegionSubdivision("it_sar", "Sardinia", "IT", 8.13, 38.86, 9.83, 41.31, 9),
                RegionSubdivision("it_sic", "Sicily", "IT", 12.43, 36.65, 15.65, 38.31, 9)
            )
        ),

        // --- J ---
        wholeCountry("JM", "Jamaica", -78.37, 17.70, -76.18, 18.53, 10),
        CountryRegionGroup(
            code = "JP",
            name = "Japan",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("jp_hok", "Hokkaido", "JP", 139.3, 41.35, 145.82, 45.55, 9),
                RegionSubdivision("jp_tohoku", "Tohoku", "JP", 139.1, 36.8, 142.1, 41.55, 9),
                RegionSubdivision("jp_kanto", "Kanto (Tokyo / Alps)", "JP", 138.4, 34.9, 140.9, 37.1, 10),
                RegionSubdivision("jp_chubu", "Chubu (Japanese Alps)", "JP", 136.0, 34.5, 139.2, 37.9, 9),
                RegionSubdivision("jp_kansai", "Kansai (Kyoto / Osaka)", "JP", 134.2, 33.4, 136.9, 35.8, 10),
                RegionSubdivision("jp_chugoku", "Chugoku & Shikoku", "JP", 130.8, 32.7, 134.8, 36.4, 9),
                RegionSubdivision("jp_kyushu", "Kyushu & Okinawa", "JP", 127.6, 26.0, 132.1, 34.0, 9)
            )
        ),
        wholeCountry("JO", "Jordan", 34.96, 29.18, 39.30, 33.37, 9),

        // --- K ---
        wholeCountry("KZ", "Kazakhstan", 46.49, 40.57, 87.31, 55.44, 6),
        wholeCountry("KE", "Kenya", 33.91, -4.68, 41.90, 5.02, 8),
        wholeCountry("KI", "Kiribati", 172.6, -2.7, 176.9, 3.4, 9),
        wholeCountry("XK", "Kosovo", 20.01, 41.86, 21.79, 43.27, 10),
        wholeCountry("KW", "Kuwait", 46.55, 28.52, 48.43, 30.10, 10),
        wholeCountry("KG", "Kyrgyzstan", 69.28, 39.17, 80.28, 43.24, 8),

        // --- L ---
        wholeCountry("LA", "Laos", 100.09, 13.91, 107.69, 22.50, 8),
        wholeCountry("LV", "Latvia", 20.97, 55.67, 28.24, 58.09, 9),
        wholeCountry("LB", "Lebanon", 35.10, 33.05, 36.62, 34.69, 10),
        wholeCountry("LS", "Lesotho", 27.01, -30.68, 29.46, -28.57, 10),
        wholeCountry("LR", "Liberia", -11.49, 4.35, -7.37, 8.55, 9),
        wholeCountry("LY", "Libya", 9.39, 19.50, 25.15, 33.17, 7),
        wholeCountry("LI", "Liechtenstein", 9.47, 47.05, 9.64, 47.27, 11),
        wholeCountry("LT", "Lithuania", 20.94, 53.90, 26.84, 56.45, 9),
        wholeCountry("LU", "Luxembourg", 5.74, 49.45, 6.53, 50.18, 10),

        // --- M ---
        wholeCountry("MG", "Madagascar", 43.22, -25.61, 50.48, -11.95, 7),
        wholeCountry("MW", "Malawi", 32.67, -17.13, 35.92, -9.37, 8),
        wholeCountry("MY", "Malaysia", 99.64, 0.85, 119.27, 7.36, 8),
        wholeCountry("MV", "Maldives", 72.69, -0.70, 73.76, 7.11, 9),
        wholeCountry("ML", "Mali", -12.24, 10.16, 4.24, 25.00, 7),
        wholeCountry("MT", "Malta", 14.18, 35.80, 14.58, 36.08, 11),
        wholeCountry("MH", "Marshall Islands", 165.0, 4.5, 172.2, 14.7, 8),
        wholeCountry("MR", "Mauritania", -17.07, 14.72, -4.83, 27.30, 7),
        wholeCountry("MU", "Mauritius", 57.31, -20.53, 57.81, -19.98, 11),
        CountryRegionGroup(
            code = "MX",
            name = "Mexico",
            subdivisionLabel = "State / Region",
            subdivisions = listOf(
                RegionSubdivision("mx_bc", "Baja California", "MX", -117.13, 28.0, -112.76, 32.72, 9),
                RegionSubdivision("mx_bcs", "Baja California Sur", "MX", -115.08, 22.87, -109.41, 28.0, 9),
                RegionSubdivision("mx_chih", "Chihuahua & Sonora", "MX", -115.0, 25.56, -103.31, 32.49, 8),
                RegionSubdivision("mx_north", "Northeast Mexico (Coahuila / Nuevo Leon)", "MX", -104.0, 22.2, -97.1, 29.9, 8),
                RegionSubdivision("mx_jal", "Jalisco & Western Mexico", "MX", -105.69, 18.93, -101.51, 22.75, 9),
                RegionSubdivision("mx_central", "Central Mexico (CDMX / Puebla / Hidalgo)", "MX", -101.5, 18.0, -96.8, 21.6, 9),
                RegionSubdivision("mx_oax", "Oaxaca & Chiapas", "MX", -98.56, 14.53, -90.37, 18.67, 8),
                RegionSubdivision("mx_qroo", "Yucatan & Quintana Roo", "MX", -91.0, 17.89, -86.71, 21.61, 9)
            )
        ),
        wholeCountry("FM", "Micronesia", 137.3, 1.0, 163.1, 10.1, 8),
        wholeCountry("MD", "Moldova", 26.62, 45.47, 30.16, 48.49, 9),
        wholeCountry("MC", "Monaco", 7.40, 43.72, 7.44, 43.75, 12),
        wholeCountry("MN", "Mongolia", 87.73, 41.58, 119.93, 52.15, 7),
        wholeCountry("ME", "Montenegro", 18.43, 41.85, 20.36, 43.56, 10),
        wholeCountry("MA", "Morocco", -13.17, 27.67, -0.99, 35.92, 8),
        wholeCountry("MZ", "Mozambique", 30.22, -26.87, 40.84, -10.47, 7),
        wholeCountry("MM", "Myanmar", 92.19, 9.78, 101.17, 28.55, 7),

        // --- N ---
        wholeCountry("NA", "Namibia", 11.73, -28.97, 25.26, -16.96, 7),
        wholeCountry("NR", "Nauru", 166.90, -0.56, 166.96, -0.50, 12),
        wholeCountry("NP", "Nepal", 80.06, 26.35, 88.20, 30.45, 9),
        wholeCountry("NL", "Netherlands", 3.36, 50.75, 7.23, 53.55, 9),
        CountryRegionGroup(
            code = "NZ",
            name = "New Zealand",
            subdivisionLabel = "Island",
            subdivisions = listOf(
                RegionSubdivision("nz_north", "North Island", "NZ", 172.6, -41.65, 178.6, -34.35, 9),
                RegionSubdivision("nz_south", "South Island", "NZ", 166.4, -47.3, 174.4, -40.5, 9)
            )
        ),
        wholeCountry("NI", "Nicaragua", -87.69, 10.71, -83.15, 15.03, 9),
        wholeCountry("NE", "Niger", 0.17, 11.69, 15.99, 23.52, 7),
        wholeCountry("NG", "Nigeria", 2.67, 4.27, 14.68, 13.89, 7),
        wholeCountry("KP", "North Korea", 124.26, 37.67, 130.67, 43.01, 8),
        wholeCountry("MK", "North Macedonia", 20.45, 40.85, 23.03, 42.37, 10),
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

        // --- O ---
        wholeCountry("OM", "Oman", 52.00, 16.65, 59.84, 26.39, 8),

        // --- P ---
        wholeCountry("PK", "Pakistan", 60.87, 23.69, 77.84, 37.08, 7),
        wholeCountry("PW", "Palau", 131.12, 2.97, 134.72, 8.09, 10),
        wholeCountry("PS", "Palestine", 34.22, 31.22, 35.57, 32.55, 10),
        wholeCountry("PA", "Panama", -83.05, 7.20, -77.17, 9.65, 9),
        wholeCountry("PG", "Papua New Guinea", 140.84, -11.66, 155.97, -1.31, 7),
        wholeCountry("PY", "Paraguay", -62.65, -27.61, -54.26, -19.29, 8),
        wholeCountry("PE", "Peru", -81.33, -18.35, -68.65, -0.04, 7),
        CountryRegionGroup(
            code = "PH",
            name = "Philippines",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("ph_luzon", "Luzon", "PH", 119.5, 12.5, 124.5, 18.7, 8),
                RegionSubdivision("ph_visayas", "Visayas & Palawan", "PH", 117.0, 8.3, 125.8, 12.8, 8),
                RegionSubdivision("ph_mindanao", "Mindanao", "PH", 121.0, 5.4, 126.6, 10.5, 8)
            )
        ),
        wholeCountry("PL", "Poland", 14.12, 49.00, 24.15, 54.84, 8),
        CountryRegionGroup(
            code = "PT",
            name = "Portugal",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("pt_mainland", "Mainland Portugal", "PT", -9.50, 36.96, -6.19, 42.15, 9),
                RegionSubdivision("pt_azores", "Azores", "PT", -31.27, 36.93, -25.01, 39.73, 10),
                RegionSubdivision("pt_madeira", "Madeira", "PT", -17.27, 32.63, -16.27, 33.12, 10)
            )
        ),

        // --- Q ---
        wholeCountry("QA", "Qatar", 50.75, 24.47, 51.64, 26.18, 10),

        // --- R ---
        wholeCountry("RO", "Romania", 20.26, 43.62, 29.71, 48.27, 8),
        CountryRegionGroup(
            code = "RU",
            name = "Russia",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("ru_west", "European Russia (Moscow / St. Petersburg)", "RU", 27.5, 50.0, 50.0, 66.0, 6),
                RegionSubdivision("ru_south", "Southern Russia & Caucasus", "RU", 36.5, 41.2, 50.0, 51.5, 7),
                RegionSubdivision("ru_ural", "Urals & Western Siberia", "RU", 50.0, 51.0, 86.0, 68.0, 6),
                RegionSubdivision("ru_east", "Eastern Siberia & Far East", "RU", 86.0, 42.3, 165.0, 72.0, 5)
            )
        ),
        wholeCountry("RW", "Rwanda", 28.86, -2.84, 30.90, -1.05, 10),

        // --- S ---
        wholeCountry("KN", "Saint Kitts and Nevis", -62.87, 17.10, -62.54, 17.42, 11),
        wholeCountry("LC", "Saint Lucia", -61.08, 13.71, -60.87, 14.11, 11),
        wholeCountry("VC", "Saint Vincent and the Grenadines", -61.46, 12.58, -61.11, 13.38, 11),
        wholeCountry("WS", "Samoa", -172.80, -14.08, -171.40, -13.43, 10),
        wholeCountry("SM", "San Marino", 12.40, 43.89, 12.52, 43.99, 12),
        wholeCountry("ST", "Sao Tome and Principe", 6.46, 0.01, 7.46, 1.70, 10),
        wholeCountry("SA", "Saudi Arabia", 34.57, 16.38, 55.67, 32.15, 7),
        wholeCountry("SN", "Senegal", -17.54, 12.31, -11.36, 16.69, 8),
        wholeCountry("RS", "Serbia", 18.84, 42.23, 23.01, 46.19, 9),
        wholeCountry("SC", "Seychelles", 55.20, -4.85, 56.00, -4.20, 11),
        wholeCountry("SL", "Sierra Leone", -13.30, 6.92, -10.27, 10.00, 9),
        wholeCountry("SG", "Singapore", 103.60, 1.16, 104.09, 1.47, 11),
        wholeCountry("SK", "Slovakia", 16.83, 47.73, 22.57, 49.61, 9),
        wholeCountry("SI", "Slovenia", 13.38, 45.42, 16.61, 46.88, 10),
        wholeCountry("SB", "Solomon Islands", 155.5, -11.85, 167.0, -6.5, 8),
        wholeCountry("SO", "Somalia", 40.99, -1.67, 51.41, 11.99, 7),
        CountryRegionGroup(
            code = "ZA",
            name = "South Africa",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("za_wc", "Western Cape (Cape Town / Garden Route)", "ZA", 17.75, -34.84, 24.22, -30.43, 8),
                RegionSubdivision("za_ec_kzn", "Eastern Cape & KwaZulu-Natal (Drakensberg)", "ZA", 22.73, -34.22, 32.89, -26.80, 8),
                RegionSubdivision("za_north", "Gauteng, Limpopo & Mpumalanga (Kruger)", "ZA", 24.7, -27.5, 32.04, -22.13, 8),
                RegionSubdivision("za_nc_fs", "Northern Cape & Free State", "ZA", 16.45, -32.95, 29.79, -24.76, 8)
            )
        ),
        wholeCountry("KR", "South Korea", 125.07, 33.11, 129.59, 38.61, 9),
        wholeCountry("SS", "South Sudan", 24.15, 3.49, 35.95, 12.24, 7),
        CountryRegionGroup(
            code = "ES",
            name = "Spain",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("es_north", "Northern Spain & Pyrenees", "ES", -9.30, 41.30, 3.33, 43.79, 8),
                RegionSubdivision("es_central", "Central Spain (Madrid / Castile)", "ES", -7.54, 38.00, -0.50, 42.00, 8),
                RegionSubdivision("es_east", "Catalonia, Valencia & Balearics", "ES", -1.53, 37.84, 4.33, 42.86, 9),
                RegionSubdivision("es_south", "Andalusia & Murcia", "ES", -7.52, 36.00, -0.65, 38.73, 8),
                RegionSubdivision("es_canary", "Canary Islands", "ES", -18.16, 27.64, -13.41, 29.42, 9)
            )
        ),
        wholeCountry("LK", "Sri Lanka", 79.65, 5.92, 81.88, 9.84, 9),
        wholeCountry("SD", "Sudan", 21.81, 8.68, 38.58, 22.23, 7),
        wholeCountry("SR", "Suriname", -58.07, 1.83, -53.98, 6.01, 8),
        CountryRegionGroup(
            code = "SE",
            name = "Sweden",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("se_south", "Southern Sweden (Gotaland)", "SE", 10.96, 55.34, 19.35, 59.30, 8),
                RegionSubdivision("se_central", "Central Sweden (Stockholm / Dalarna)", "SE", 11.75, 58.60, 19.20, 62.50, 8),
                RegionSubdivision("se_north", "Northern Sweden (Norrland / Lapland)", "SE", 12.00, 62.00, 24.17, 69.06, 7)
            )
        ),
        CountryRegionGroup(
            code = "CH",
            name = "Switzerland",
            subdivisionLabel = "Canton / Region",
            subdivisions = listOf(
                RegionSubdivision("ch_all", "Switzerland (Full Country)", "CH", 5.96, 45.82, 10.49, 47.81, 9),
                RegionSubdivision("ch_gr", "Graubuenden", "CH", 8.65, 46.17, 10.49, 47.07, 10),
                RegionSubdivision("ch_vs", "Valais", "CH", 6.77, 45.86, 8.48, 46.66, 10),
                RegionSubdivision("ch_be", "Bern", "CH", 6.86, 46.33, 8.46, 47.34, 10),
                RegionSubdivision("ch_vd", "Vaud", "CH", 6.06, 46.19, 7.25, 46.98, 10),
                RegionSubdivision("ch_ti", "Ticino", "CH", 8.38, 45.82, 9.16, 46.63, 10),
                RegionSubdivision("ch_zh", "Zurich", "CH", 8.36, 47.16, 8.98, 47.69, 10)
            )
        ),
        wholeCountry("SY", "Syria", 35.73, 32.31, 42.38, 37.32, 8),

        // --- T ---
        wholeCountry("TW", "Taiwan", 119.31, 21.90, 122.01, 25.30, 9),
        wholeCountry("TJ", "Tajikistan", 67.39, 36.67, 75.14, 41.04, 8),
        wholeCountry("TZ", "Tanzania", 29.34, -11.75, 40.44, -0.99, 7),
        wholeCountry("TH", "Thailand", 97.34, 5.61, 105.64, 20.46, 8),
        wholeCountry("TL", "Timor-Leste", 124.04, -9.50, 127.34, -8.13, 10),
        wholeCountry("TG", "Togo", -0.15, 6.10, 1.81, 11.14, 9),
        wholeCountry("TO", "Tonga", -175.68, -21.46, -173.91, -15.56, 10),
        wholeCountry("TT", "Trinidad and Tobago", -61.93, 10.04, -60.49, 11.35, 10),
        wholeCountry("TN", "Tunisia", 7.52, 30.24, 11.60, 37.54, 8),
        CountryRegionGroup(
            code = "TR",
            name = "Turkey",
            subdivisionLabel = "Region",
            subdivisions = listOf(
                RegionSubdivision("tr_west", "Western Turkey (Istanbul / Aegean)", "TR", 25.67, 36.00, 33.50, 42.11, 8),
                RegionSubdivision("tr_central", "Central & Mediterranean Turkey", "TR", 29.00, 35.82, 38.00, 42.05, 8),
                RegionSubdivision("tr_east", "Eastern Turkey (Anatolia / Black Sea)", "TR", 37.00, 36.80, 44.82, 41.60, 8)
            )
        ),
        wholeCountry("TM", "Turkmenistan", 52.44, 35.14, 66.68, 42.80, 7),
        wholeCountry("TV", "Tuvalu", 176.07, -10.80, 179.87, -5.64, 10),

        // --- U ---
        wholeCountry("UG", "Uganda", 29.57, -1.48, 35.04, 4.23, 8),
        wholeCountry("UA", "Ukraine", 22.14, 44.39, 40.23, 52.38, 7),
        wholeCountry("AE", "United Arab Emirates", 51.58, 22.63, 56.38, 26.08, 9),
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
        wholeCountry("UY", "Uruguay", -58.44, -34.97, -53.07, -30.08, 9),
        wholeCountry("UZ", "Uzbekistan", 55.99, 37.18, 73.14, 45.59, 7),

        // --- V ---
        wholeCountry("VU", "Vanuatu", 166.52, -20.25, 170.24, -13.07, 9),
        wholeCountry("VA", "Vatican City", 12.44, 41.90, 12.46, 41.91, 13),
        wholeCountry("VE", "Venezuela", -73.35, 0.65, -59.80, 12.20, 7),
        wholeCountry("VN", "Vietnam", 102.14, 8.56, 109.47, 23.39, 8),

        // --- Y ---
        wholeCountry("YE", "Yemen", 42.55, 12.11, 54.53, 19.00, 8),

        // --- Z ---
        wholeCountry("ZM", "Zambia", 21.99, -18.08, 33.71, -8.22, 7),
        wholeCountry("ZW", "Zimbabwe", 25.24, -22.42, 33.07, -15.61, 8)
    ).sortedBy { it.name }

    private val subdivisionsById: Map<String, RegionSubdivision> by lazy {
        countries.flatMap { it.subdivisions }.associateBy { it.id }
    }

    fun findSubdivisionById(id: String): RegionSubdivision? = subdivisionsById[id]
}
