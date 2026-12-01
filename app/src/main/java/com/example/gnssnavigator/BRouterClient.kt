package com.example.gnssnavigator

import android.content.*
import android.os.Bundle
import btools.routingapp.IBRouterService
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

class BRouterClient(private val context: Context) {
    private var service: IBRouterService? = null
    private var bound=false
    private val connecting=AtomicBoolean(false)

    private val conn=object:ServiceConnection{
        override fun onServiceConnected(name:ComponentName?, binder:IBinder?) {
            service=IBRouterService.Stub.asInterface(binder); bound=true; connecting.set(false)
        }
        override fun onServiceDisconnected(name:ComponentName?){service=null;bound=false}
    }

    fun connect(): Boolean {
        if(bound) return true
        if(connecting.getAndSet(true)) return false
        val intent=Intent().apply{
            setPackage("btools.routingapp")
            action="btools.routingapp.IBRouterService"
        }
        return try {
            context.bindService(intent,conn,Context.BIND_AUTO_CREATE)
        } catch(e:Exception){ connecting.set(false); false }
    }

    suspend fun route(fromLat:Double,fromLon:Double,toLat:Double,toLon:Double): String? =
        withContext(Dispatchers.IO) {
            if(!bound && !connect()) return@withContext null
            try {
                val b=Bundle()
                b.putString("lonlats","$fromLon,$fromLat|$toLon,$toLat")
                b.putString("v","motorcar")
                b.putString("fast","1")
                b.putString("format","gpx")
                b.putString("timode","3")
                service?.getTrackFromParams(b)
            } catch(e:Exception){null}
        }

    fun close(){ if(bound){context.unbindService(conn);bound=false} }
}
