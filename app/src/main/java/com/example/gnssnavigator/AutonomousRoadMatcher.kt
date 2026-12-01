package com.example.gnssnavigator

import kotlin.math.*

data class RoadCandidate(
    val points: List<org.mapsforge.core.model.LatLong>,
    val headingError: Double,
    val distanceToStart: Double
)

object AutonomousRoadMatcher {
    private fun hav(aLat:Double,aLon:Double,bLat:Double,bLon:Double):Double{
        val r=6371000.0
        val p1=Math.toRadians(aLat); val p2=Math.toRadians(bLat)
        val dp=Math.toRadians(bLat-aLat); val dl=Math.toRadians(bLon-aLon)
        val x=sin(dp/2).pow(2)+cos(p1)*cos(p2)*sin(dl/2).pow(2)
        return 2*r*asin(sqrt(x))
    }
    private fun bearing(aLat:Double,aLon:Double,bLat:Double,bLon:Double):Double{
        val p1=Math.toRadians(aLat); val p2=Math.toRadians(bLat)
        val dl=Math.toRadians(bLon-aLon)
        val y=sin(dl)*cos(p2)
        val x=cos(p1)*sin(p2)-sin(p1)*cos(p2)*cos(dl)
        return (Math.toDegrees(atan2(y,x))+360)%360
    }
    private fun diff(a:Double,b:Double):Double{
        val d=abs((a-b+540)%360-180)
        return d
    }
    fun score(points:List<org.mapsforge.core.model.LatLong>,lat:Double,lon:Double,heading:Double):RoadCandidate?{
        if(points.size<2 || heading.isNaN()) return null
        val p0=points.first()
        val p1=points[minOf(3,points.lastIndex)]
        val h=bearing(p0.latitude,p0.longitude,p1.latitude,p1.longitude)
        return RoadCandidate(points,diff(h,heading),hav(lat,lon,p0.latitude,p0.longitude))
    }
}
