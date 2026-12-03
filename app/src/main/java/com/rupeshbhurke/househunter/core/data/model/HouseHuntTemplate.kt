package com.rupeshbhurke.househunter.core.data.model

import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_BASICS
import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_BUILDING
import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_EVALUATION
import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_LISTING
import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_LOCATION
import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_MONEY
import com.rupeshbhurke.househunter.core.data.model.FieldDef.Companion.GROUP_VISIT_CHECKS

/**
 * The built-in template seeded for every collection. Every field is optional.
 *
 * Keys are stored with each value, so an existing key must never be renamed; labels, groups
 * and order can change freely because the template is re-synced at every launch.
 */
object HouseHuntTemplate {
    const val ID = "house_hunt"
    const val NAME = "House Hunt"

    object Keys {
        const val SOURCE = "source"
        const val LISTING_URL = "listing_url"
        const val DEAL = "deal"
        const val NEGOTIABLE = "negotiable"

        const val ADDRESS = "address"
        const val LOCALITY = "locality"
        const val STATION = "station"
        const val STATION_WALK_MIN = "station_walk_min"

        const val SOCIETY = "society"
        const val BHK = "bhk"
        const val FLOOR = "floor"
        const val AREA_SQFT = "area_sqft"
        const val AREA_TYPE = "area_type"
        const val FACING = "facing"
        const val BATHROOMS = "bathrooms"
        const val BALCONIES = "balconies"
        const val FURNISHING = "furnishing"
        const val PARKING = "parking"

        const val SCHEME = "scheme"
        const val FLAT_TYPE = "flat_type"
        const val YEAR = "year"
        const val TOTAL_FLOORS = "total_floors"
        const val POSSESSION = "possession"
        const val POSSESSION_DATE = "possession_date"
        const val OWNERSHIP = "ownership"
        const val RERA_ID = "rera_id"
        const val OC = "oc"
        const val CC = "cc"
        const val LIFT = "lift"

        const val PRICE_FROM = "price_from"
        const val PRICE_TO = "price_to"
        const val PRICE = "price"
        const val DEPOSIT = "deposit"
        const val MAINTENANCE = "maintenance"
        const val BROKERAGE = "brokerage"

        const val WATER_SUPPLY = "water_supply"
        const val WATER_PRESSURE = "water_pressure"
        const val SEEPAGE = "seepage"
        const val LIGHT = "light_ventilation"
        const val NOISE = "noise"
        const val MOBILE_SIGNAL = "mobile_signal"
        const val POWER_BACKUP = "power_backup"

        const val PROS = "pros"
        const val CONS = "cons"
        const val VISIT_DATE = "visit_date"
        const val VISIT_TIME = "visit_time"
    }

    /** Values that describe one visit, so a duplicated flat starts without them. */
    val visitKeys: Set<String> = setOf(Keys.VISIT_DATE, Keys.VISIT_TIME)

    private val yesNo = listOf("Yes", "No")
    private val goodOkPoor = listOf("Good", "OK", "Poor")

    private fun choice(key: String, label: String, group: String, vararg options: String) =
        FieldDef(key, label, FieldType.ENUM, group, options = options.toList())

    val fields: List<FieldDef> = listOf(
        choice(Keys.SOURCE, "Source", GROUP_LISTING, "99acres", "MagicBricks", "Housing.com", "NoBroker", "Agent", "WhatsApp", "Other"),
        FieldDef(Keys.LISTING_URL, "Listing link", FieldType.TEXT, GROUP_LISTING),
        choice(Keys.DEAL, "Buy / rent", GROUP_LISTING, "Buy", "Rent"),
        FieldDef(Keys.NEGOTIABLE, "Negotiable", FieldType.ENUM, GROUP_LISTING, options = yesNo),

        FieldDef(Keys.ADDRESS, "Address", FieldType.LONG_TEXT, GROUP_LOCATION),
        FieldDef(Keys.LOCALITY, "Locality", FieldType.TEXT, GROUP_LOCATION),
        FieldDef(Keys.STATION, "Nearest station", FieldType.TEXT, GROUP_LOCATION),
        FieldDef(Keys.STATION_WALK_MIN, "Walk to station (min)", FieldType.NUMBER, GROUP_LOCATION),

        FieldDef(Keys.SOCIETY, "Building / society", FieldType.TEXT, GROUP_BASICS),
        choice(Keys.BHK, "BHK", GROUP_BASICS, "1 RK", "1 BHK", "2 BHK", "3 BHK", "4 BHK", "5+ BHK"),
        FieldDef(Keys.FLOOR, "Floor", FieldType.TEXT, GROUP_BASICS),
        FieldDef(Keys.AREA_SQFT, "Area (sq ft)", FieldType.NUMBER, GROUP_BASICS),
        choice(Keys.AREA_TYPE, "Area type", GROUP_BASICS, "Carpet", "RERA Carpet", "Built-up", "Super built-up"),
        choice(Keys.FACING, "Facing", GROUP_BASICS, "N", "NE", "E", "SE", "S", "SW", "W", "NW"),
        FieldDef(Keys.BATHROOMS, "Bathrooms", FieldType.NUMBER, GROUP_BASICS),
        FieldDef(Keys.BALCONIES, "Balconies", FieldType.NUMBER, GROUP_BASICS),
        choice(Keys.FURNISHING, "Furnishing", GROUP_BASICS, "Unfurnished", "Semi furnished", "Fully furnished"),
        choice(Keys.PARKING, "Parking", GROUP_BASICS, "Covered", "Open", "None"),

        choice(Keys.SCHEME, "Scheme", GROUP_BUILDING, "Regular", "SRA", "MHADA", "Society redevelopment"),
        choice(Keys.FLAT_TYPE, "Flat type", GROUP_BUILDING, "Free sale", "Rehab"),
        FieldDef(Keys.YEAR, "Year (built / allotted)", FieldType.NUMBER, GROUP_BUILDING),
        FieldDef(Keys.TOTAL_FLOORS, "Total floors", FieldType.NUMBER, GROUP_BUILDING),
        choice(Keys.POSSESSION, "Possession", GROUP_BUILDING, "Ready to move", "Under construction"),
        FieldDef(Keys.POSSESSION_DATE, "Possession date", FieldType.DATE, GROUP_BUILDING),
        choice(Keys.OWNERSHIP, "Ownership", GROUP_BUILDING, "Co-op society", "Freehold", "Leasehold"),
        FieldDef(Keys.RERA_ID, "RERA ID", FieldType.TEXT, GROUP_BUILDING),
        FieldDef(Keys.OC, "OC received", FieldType.ENUM, GROUP_BUILDING, options = yesNo),
        FieldDef(Keys.CC, "CC received", FieldType.ENUM, GROUP_BUILDING, options = yesNo),
        FieldDef(Keys.LIFT, "Lift", FieldType.ENUM, GROUP_BUILDING, options = yesNo),

        FieldDef(Keys.PRICE_FROM, "Price from", FieldType.MONEY, GROUP_MONEY),
        FieldDef(Keys.PRICE_TO, "Price to", FieldType.MONEY, GROUP_MONEY),
        FieldDef(Keys.PRICE, "Rent / price", FieldType.MONEY, GROUP_MONEY),
        FieldDef(Keys.DEPOSIT, "Deposit", FieldType.MONEY, GROUP_MONEY),
        FieldDef(Keys.MAINTENANCE, "Maintenance", FieldType.MONEY, GROUP_MONEY),
        FieldDef(Keys.BROKERAGE, "Brokerage", FieldType.MONEY, GROUP_MONEY),

        choice(Keys.WATER_SUPPLY, "Water supply", GROUP_VISIT_CHECKS, "24 hours", "Fixed hours", "Tanker"),
        FieldDef(Keys.WATER_PRESSURE, "Water pressure", FieldType.ENUM, GROUP_VISIT_CHECKS, options = goodOkPoor),
        choice(Keys.SEEPAGE, "Seepage / leaks", GROUP_VISIT_CHECKS, "None", "Some", "Bad"),
        FieldDef(Keys.LIGHT, "Light & ventilation", FieldType.RATING, GROUP_VISIT_CHECKS),
        choice(Keys.NOISE, "Noise", GROUP_VISIT_CHECKS, "Quiet", "Some", "Noisy"),
        FieldDef(Keys.MOBILE_SIGNAL, "Mobile signal", FieldType.ENUM, GROUP_VISIT_CHECKS, options = goodOkPoor),
        choice(Keys.POWER_BACKUP, "Power backup", GROUP_VISIT_CHECKS, "Full", "Lift & common areas", "None"),

        FieldDef(Keys.PROS, "Pros", FieldType.LONG_TEXT, GROUP_EVALUATION),
        FieldDef(Keys.CONS, "Cons", FieldType.LONG_TEXT, GROUP_EVALUATION),
        FieldDef(Keys.VISIT_DATE, "Visit date", FieldType.DATE, GROUP_EVALUATION),
        FieldDef(Keys.VISIT_TIME, "Visit time", FieldType.TIME, GROUP_EVALUATION),
    )
}
