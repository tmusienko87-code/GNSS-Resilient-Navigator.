package com.example.gnssnavigator

import org.mapsforge.core.model.LatLong
import kotlin.math.*

class RouteMatcher(private val route: List<LatLong>) {
    data class Match(val point: LatLong, val index: Int, val distanceM: Double)

    fun nearest(lat: Double, lon: Double): Match? {
        if (route.isEmpty()) return null
        var best: Match? = null
        for (i in route.indices) {
            val p=route[i]
            val d=distance(lat,lon,p.latitude,p.longitude)
            if(best==null || d<best!!.distanceM) best=Match(p,i,d)
        }
        return best
    }

    private fun distance(aLat:Double,aLon:Double,bLat:Double,bLon:Double):Double {
        val r=6371000.0
        val p1=Math.toRadians(aLat); val p2=Math.toRadians(bLat)
        val dp=Math.toRadians(bLat-aLat); val dl=Math.toRadians(bLon-aLon)
        val x=sin(dp/2).pow(2)+cos(p1)*cos(p2)*sin(dl/2).pow(2)
        return 2*r*asin(sqrt(x))
    }
}
