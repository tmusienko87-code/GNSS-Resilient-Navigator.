package com.example.gnssnavigator

import org.mapsforge.core.model.LatLong

object GpxParser {
    private val re = Regex("""<trkpt\s+lat="([^"]+)"\s+lon="([^"]+)"""")
    fun parse(xml:String): List<LatLong> = re.findAll(xml).mapNotNull {
        val lat=it.groupValues[1].toDoubleOrNull()
        val lon=it.groupValues[2].toDoubleOrNull()
        if(lat!=null && lon!=null) LatLong(lat,lon) else null
    }.toList()
}
