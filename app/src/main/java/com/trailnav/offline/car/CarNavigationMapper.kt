package com.trailnav.offline.car

import androidx.car.app.CarContext
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.core.graphics.drawable.IconCompat
import com.trailnav.offline.R
import com.trailnav.offline.data.model.ActiveDestination
import com.trailnav.offline.data.model.ComputedRoute
import com.trailnav.offline.data.model.LiveNavigationState
import com.trailnav.offline.data.model.UnitSystem
import com.trailnav.offline.data.nav.NavigationGuidance
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Maps TrailNav's navigation model into AndroidX Car App Library navigation primitives
 * (RoutingInfo, TravelEstimate, Trip, Step, Maneuver, Distance).
 */
object CarNavigationMapper {

    val ROAD_BANNER_COLOR: CarColor = CarColor.createCustom(0xFF0E4D2F.toInt(), 0xFF0B2A1E.toInt())
    val OFFROAD_BANNER_COLOR: CarColor = CarColor.createCustom(0xFF5D3A00.toInt(), 0xFF3E2600.toInt())

    fun toCarDistance(meters: Double, units: UnitSystem): Distance {
        val safeMeters = if (meters.isFinite() && meters >= 0.0) meters else 0.0
        return when (units) {
            UnitSystem.METRIC -> when {
                safeMeters >= 10_000.0 -> Distance.create(safeMeters / 1000.0, Distance.UNIT_KILOMETERS)
                safeMeters >= 1_000.0 -> Distance.create(safeMeters / 1000.0, Distance.UNIT_KILOMETERS_P1)
                else -> Distance.create(safeMeters, Distance.UNIT_METERS)
            }
            UnitSystem.IMPERIAL -> {
                val miles = safeMeters / 1609.344
                when {
                    miles >= 10.0 -> Distance.create(miles, Distance.UNIT_MILES)
                    miles >= 0.1 -> Distance.create(miles, Distance.UNIT_MILES_P1)
                    else -> Distance.create(safeMeters * 3.28084, Distance.UNIT_FEET)
                }
            }
        }
    }

    fun toCarManeuver(carContext: CarContext, maneuverType: Int): Maneuver {
        val (carType, iconRes) = when (maneuverType) {
            NavigationGuidance.MANEUVER_DIRECT_COMPASS ->
                Maneuver.TYPE_STRAIGHT to R.drawable.ic_maneuver_compass
            NavigationGuidance.MANEUVER_START,
            NavigationGuidance.MANEUVER_START_LEFT,
            NavigationGuidance.MANEUVER_START_RIGHT ->
                Maneuver.TYPE_DEPART to R.drawable.ic_maneuver_straight
            NavigationGuidance.MANEUVER_RIGHT ->
                Maneuver.TYPE_TURN_NORMAL_RIGHT to R.drawable.ic_maneuver_right
            NavigationGuidance.MANEUVER_EXIT_RIGHT ->
                Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT to R.drawable.ic_maneuver_right
            NavigationGuidance.MANEUVER_RAMP_RIGHT ->
                Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT to R.drawable.ic_maneuver_right
            NavigationGuidance.MANEUVER_LEFT ->
                Maneuver.TYPE_TURN_NORMAL_LEFT to R.drawable.ic_maneuver_left
            NavigationGuidance.MANEUVER_EXIT_LEFT ->
                Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT to R.drawable.ic_maneuver_left
            NavigationGuidance.MANEUVER_RAMP_LEFT ->
                Maneuver.TYPE_ON_RAMP_NORMAL_LEFT to R.drawable.ic_maneuver_left
            NavigationGuidance.MANEUVER_SLIGHT_RIGHT ->
                Maneuver.TYPE_TURN_SLIGHT_RIGHT to R.drawable.ic_maneuver_slight_right
            NavigationGuidance.MANEUVER_STAY_RIGHT ->
                Maneuver.TYPE_KEEP_RIGHT to R.drawable.ic_maneuver_slight_right
            NavigationGuidance.MANEUVER_SLIGHT_LEFT ->
                Maneuver.TYPE_TURN_SLIGHT_LEFT to R.drawable.ic_maneuver_slight_left
            NavigationGuidance.MANEUVER_STAY_LEFT ->
                Maneuver.TYPE_KEEP_LEFT to R.drawable.ic_maneuver_slight_left
            NavigationGuidance.MANEUVER_SHARP_RIGHT ->
                Maneuver.TYPE_TURN_SHARP_RIGHT to R.drawable.ic_maneuver_right
            NavigationGuidance.MANEUVER_SHARP_LEFT ->
                Maneuver.TYPE_TURN_SHARP_LEFT to R.drawable.ic_maneuver_left
            NavigationGuidance.MANEUVER_UTURN_LEFT ->
                Maneuver.TYPE_U_TURN_LEFT to R.drawable.ic_maneuver_uturn_left
            NavigationGuidance.MANEUVER_UTURN_RIGHT ->
                Maneuver.TYPE_U_TURN_RIGHT to R.drawable.ic_maneuver_uturn_right
            NavigationGuidance.MANEUVER_MERGE ->
                Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED to R.drawable.ic_maneuver_straight
            NavigationGuidance.MANEUVER_ROUNDABOUT_ENTER ->
                Maneuver.TYPE_ROUNDABOUT_ENTER_CW to R.drawable.ic_maneuver_roundabout
            NavigationGuidance.MANEUVER_ROUNDABOUT_EXIT ->
                Maneuver.TYPE_ROUNDABOUT_EXIT_CW to R.drawable.ic_maneuver_roundabout
            NavigationGuidance.MANEUVER_FERRY_ENTER,
            NavigationGuidance.MANEUVER_FERRY_EXIT ->
                Maneuver.TYPE_FERRY_BOAT to R.drawable.ic_maneuver_straight
            NavigationGuidance.MANEUVER_ARRIVE ->
                Maneuver.TYPE_DESTINATION to R.drawable.ic_maneuver_arrive
            NavigationGuidance.MANEUVER_ARRIVE_LEFT ->
                Maneuver.TYPE_DESTINATION_LEFT to R.drawable.ic_maneuver_arrive
            NavigationGuidance.MANEUVER_ARRIVE_RIGHT ->
                Maneuver.TYPE_DESTINATION_RIGHT to R.drawable.ic_maneuver_arrive
            else ->
                Maneuver.TYPE_STRAIGHT to R.drawable.ic_maneuver_straight
        }

        val icon = CarIcon.Builder(IconCompat.createWithResource(carContext, iconRes)).build()
        return Maneuver.Builder(carType)
            .setIcon(icon)
            .build()
    }

    fun buildCurrentStep(
        carContext: CarContext,
        destination: ActiveDestination,
        liveNav: LiveNavigationState
    ): Step {
        val cue = liveNav.nextInstruction.ifBlank { "Head toward ${destination.name}" }
        val stepBuilder = Step.Builder(cue)
            .setManeuver(toCarManeuver(carContext, liveNav.nextManeuverType))
        val road = liveNav.nextStreetName
        if (!road.isNullOrBlank()) {
            stepBuilder.setRoad(road)
        }
        return stepBuilder.build()
    }

    fun buildRoutingInfo(
        carContext: CarContext,
        destination: ActiveDestination,
        route: ComputedRoute?,
        liveNav: LiveNavigationState?,
        isComputingRoute: Boolean,
        units: UnitSystem
    ): RoutingInfo {
        if ((isComputingRoute && route == null) || liveNav == null) {
            return RoutingInfo.Builder()
                .setLoading(true)
                .build()
        }

        val currentStep = buildCurrentStep(carContext, destination, liveNav)
        val currentDist = toCarDistance(liveNav.distanceToNextTurnMeters, units)

        val builder = RoutingInfo.Builder()
            .setCurrentStep(currentStep, currentDist)

        val following = liveNav.followingInstruction
        if (liveNav.isRoadRoute && !following.isNullOrBlank()) {
            val nextIcon = CarIcon.Builder(
                IconCompat.createWithResource(carContext, R.drawable.ic_maneuver_straight)
            ).build()
            val nextStep = Step.Builder(following)
                .setManeuver(
                    Maneuver.Builder(Maneuver.TYPE_STRAIGHT)
                        .setIcon(nextIcon)
                        .build()
                )
                .build()
            builder.setNextStep(nextStep)
        }

        return builder.build()
    }

    fun buildDestinationTravelEstimate(
        destination: ActiveDestination,
        liveNav: LiveNavigationState?,
        units: UnitSystem
    ): TravelEstimate {
        val remainingMeters = liveNav?.remainingDistanceMeters ?: 0.0
        val remainingDistance = toCarDistance(remainingMeters, units)
        val remainingSec = liveNav?.remainingDurationSeconds
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.roundToLong()
            ?: TravelEstimate.REMAINING_TIME_UNKNOWN

        val nowMillis = System.currentTimeMillis()
        val arrivalMillis = if (remainingSec >= 0L) {
            nowMillis + remainingSec * 1000L
        } else {
            nowMillis
        }

        return TravelEstimate.Builder(
            remainingDistance,
            DateTimeWithZone.create(arrivalMillis, TimeZone.getDefault())
        )
            .setRemainingTimeSeconds(remainingSec)
            .setTripText(CarText.create(destination.name))
            .build()
    }

    fun buildTrip(
        carContext: CarContext,
        destination: ActiveDestination,
        route: ComputedRoute?,
        liveNav: LiveNavigationState?,
        isComputingRoute: Boolean,
        units: UnitSystem
    ): Trip {
        val carDest = Destination.Builder()
            .setName(destination.name)
            .build()
        val destEstimate = buildDestinationTravelEstimate(destination, liveNav, units)

        val builder = Trip.Builder()
            .addDestination(carDest, destEstimate)

        if ((isComputingRoute && route == null) || liveNav == null) {
            builder.setLoading(true)
            return builder.build()
        }

        val currentStep = buildCurrentStep(carContext, destination, liveNav)
        val stepDist = toCarDistance(liveNav.distanceToNextTurnMeters, units)
        val stepEstimate = TravelEstimate.Builder(
            stepDist,
            DateTimeWithZone.create(System.currentTimeMillis(), TimeZone.getDefault())
        )
            .setRemainingTimeSeconds(TravelEstimate.REMAINING_TIME_UNKNOWN)
            .build()

        builder.addStep(currentStep, stepEstimate)
        val road = liveNav.nextStreetName
        if (!road.isNullOrBlank()) {
            builder.setCurrentRoad(road)
        }
        return builder.build()
    }
}
