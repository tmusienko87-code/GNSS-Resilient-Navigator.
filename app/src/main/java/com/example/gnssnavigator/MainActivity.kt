package com.example.gnssnavigator

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.location.*
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.*
import android.view.Gravity
import android.widget.*
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.*
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Point
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.overlay.Marker
import org.mapsforge.map.layer.overlay.Polyline
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.rendertheme.InternalRenderTheme
import org.mapsforge.map.reader.MapFile
import java.io.File
import kotlin.math.*

class MainActivity : Activity(), LocationListener, SensorEventListener {
    private lateinit var mapView:MapView
    private lateinit var status:TextView
    private lateinit var locationManager:LocationManager
    private lateinit var sensorManager:SensorManager
    private val motionTracker=VehicleMotionTracker()
    private var rotationSensor:Sensor?=null
    private var accelerationSensor:Sensor?=null
    private var latestAzimuth:Double?=null
    private var pendingCourseCalibration=false
    private var marker:Marker?=null
    private var trackLayer:Polyline?=null
    private var routeLayer:Polyline?=null
    private var baseMapLayer:TileRendererLayer?=null
    private var tileCache:TileCache?=null
    private val selectMapRequest=410
    private val points=mutableListOf<LatLong>()
    private var route=emptyList<LatLong>()
    private var matcher:RouteMatcher?=null
    private var estimated:Location?=null
    private var speed=0.0
    private var bearing=Double.NaN
    private var gnssLostAt=0L
    private var lastGnssUpdateMs=0L
    private var lastSpeedUpdateMs=0L
    private var lastBearingUpdateMs=0L
    private var lastTickMs=0L
    private var estimatedErrorM=0.0
    private var pendingObdPermission=false
    private var obd:ObdSpeedService?=null
    private var brouter:BRouterClient?=null
    private var autoMatching=false
    private var lastProbeMs=0L
    private var lastMatched:List<LatLong> = emptyList()
    private val handler=Handler(Looper.getMainLooper())

    private val ticker=object:Runnable{
        override fun run(){
            val now=System.currentTimeMillis()
            val e=estimated
            // Android may leave the GPS provider enabled while RF interference prevents fixes.
            if (lastGnssUpdateMs > 0L && now-lastGnssUpdateMs > 3000L && gnssLostAt == 0L) {
                gnssLostAt = now
                status.text = "GNSS нет обновлений — автономная оценка"
            }
            if(e!=null && gnssLostAt>0){
                val dt=if(lastTickMs>0L) ((now-lastTickMs)/1000.0).coerceIn(0.0,1.0) else 0.5
                estimatedErrorM += (1.2 + speed * 0.08) * dt
                // The tracker uses relative phone yaw, calibrated against a reliable GNSS course.
                // The phone must remain rigidly mounted; absolute handset azimuth is never used as course.
                val speedFresh = lastSpeedUpdateMs > 0L && now-lastSpeedUpdateMs <= 10000L
                val trackedHeading = motionTracker.heading(now)
                val headingReady = trackedHeading != null
                val stationary = motionTracker.isStationary(speed, now)
                if(speedFresh && headingReady && speed>1.5 && !stationary && estimatedErrorM < 75.0){
                    val activeHeading = trackedHeading!!
                    val d=speed*dt
                    e.latitude += d*cos(Math.toRadians(activeHeading))/111320.0
                    e.longitude += d*sin(Math.toRadians(activeHeading))/(111320.0*cos(Math.toRadians(e.latitude)))
                    val mm=matcher?.nearest(e.latitude,e.longitude)
                    if(mm!=null && mm.distanceM<35 && estimatedErrorM<35.0){
                        e.latitude=mm.point.latitude
                        e.longitude=mm.point.longitude
                        status.text="ОЦЕНКА + ПРИВЯЗКА К ДОРОГЕ | ${(speed*3.6).roundToInt()} км/ч"
                    } else {
                        status.text="АВТОНОМНАЯ ОЦЕНКА | ${(speed*3.6).roundToInt()} км/ч | ошибка растёт"
                        if(autoMatching && System.currentTimeMillis()-lastProbeMs>3500L) {
                            lastProbeMs=System.currentTimeMillis()
                            CoroutineScope(Dispatchers.Main).launch { autonomousProbe() }
                        }
                    }
                    points.add(LatLong(e.latitude,e.longitude))
                    redraw()
                } else {
                    status.text = when {
                        !speedFresh -> "GNSS немає | швидкість застаріла — оцінку зупинено"
                        !headingReady -> "GNSS немає | курс не відкалібрований або датчик застарів"
                        stationary || speed <= 1.5 -> "GNSS немає | автомобіль стоїть або швидкість замала"
                        else -> "GNSS немає | похибка завелика — оцінку зупинено"
                    }
                }
            }
            lastTickMs=now
            handler.postDelayed(this,500)
        }
    }

    override fun onCreate(s:Bundle?){
        super.onCreate(s); AndroidGraphicFactory.createInstance(application)
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        status=TextView(this).apply{text="GNSS Resilient Navigator v0.11";setPadding(12,12,12,12)}
        root.addView(status)
        mapView=MapView(this);root.addView(mapView,LinearLayout.LayoutParams(-1,0,1f))
        val row=LinearLayout(this).apply{gravity=Gravity.CENTER}
        val center=Button(this).apply{text="Моя позиция";setOnClickListener{estimated?.let{mapView.model.mapViewPosition.setCenter(LatLong(it.latitude,it.longitude))}}}
        val routeBtn=Button(this).apply{text="Маршрут";setOnClickListener{askDestination()}}
        val autoBtn=Button(this).apply{text="Авто-Match";setOnClickListener{autoMatching=!autoMatching;status.text=if(autoMatching)"Авто-Match: ВКЛ" else "Авто-Match: ВЫКЛ"}}
        val obdBtn=Button(this).apply{text="OBD";setOnClickListener{connectObd()}}
        val mapBtn=Button(this).apply{text="Офлайн-карта";setOnClickListener{selectOfflineMap()}}
        row.addView(center);row.addView(routeBtn);row.addView(autoBtn);row.addView(obdBtn);root.addView(row)
        root.addView(mapBtn)
        setContentView(root)

        val mf=File(filesDir,"kyiv.map")
        if(mf.exists()) openOfflineMapFile(mf)
        else {
            mapView.setZoomLevel(12.toByte())
            mapView.model.mapViewPosition.setCenter(LatLong(50.4501,30.5234))
            status.text="Офлайн-карта не установлена. Нажмите «Офлайн-карта» и выберите файл Mapsforge .map"
        }

        locationManager=getSystemService(LOCATION_SERVICE) as LocationManager
        sensorManager=getSystemService(SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        accelerationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if(ActivityCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this,arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),10)
        else startGnss()
        brouter=BRouterClient(this); brouter!!.connect()
        handler.post(ticker)
    }

    private fun selectOfflineMap(){
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // SAF providers do not consistently register the Mapsforge .map MIME type.
            type="*/*"
        }
        startActivityForResult(intent,selectMapRequest)
    }

    @Deprecated("Legacy callback retained for compatibility with the current Activity implementation")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==selectMapRequest && resultCode==RESULT_OK){
            val uri=data?.data ?: return
            val target=File(filesDir,"kyiv.map")
            val temp=File(filesDir,"kyiv.map.tmp")
            val backup=File(filesDir,"kyiv.map.bak")
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Не удалось открыть выбранный файл")
                if (temp.length() < 1024L) throw IllegalArgumentException("Файл слишком маленький для карты Mapsforge")

                // Parse and validate the map header before touching the currently installed map.
                val check=MapFile(temp)
                try {
                    val bounds=check.boundingBox
                    if (50.4501 !in bounds.minLatitude..bounds.maxLatitude ||
                        30.5234 !in bounds.minLongitude..bounds.maxLongitude) {
                        throw IllegalArgumentException("Карта не охватывает центр Киева")
                    }
                } finally { check.close() }

                backup.delete()
                if (target.exists() && !target.renameTo(backup)) throw IllegalStateException("Не удалось сохранить предыдущую карту")
                if (!temp.renameTo(target)) {
                    if (backup.exists()) backup.renameTo(target)
                    throw IllegalStateException("Не удалось установить новую карту")
                }
                if (openOfflineMapFile(target)) {
                    backup.delete()
                } else {
                    target.delete()
                    if (backup.exists()) backup.renameTo(target)
                    if (target.exists()) openOfflineMapFile(target)
                }
            } catch(e:Exception){
                temp.delete()
                if (!target.exists() && backup.exists()) backup.renameTo(target)
                status.text="Ошибка загрузки карты: ${e.message ?: "неподдерживаемый файл"}"
            }
        }
    }

    private fun openOfflineMapFile(file:File):Boolean {
        var newMap:MapFile?=null
        var newCache:TileCache?=null
        try {
            // Build the replacement first. If it fails, the currently visible map stays intact.
            newMap=MapFile(file)
            val bounds=newMap.boundingBox
            if (50.4501 !in bounds.minLatitude..bounds.maxLatitude ||
                30.5234 !in bounds.minLongitude..bounds.maxLongitude) {
                throw IllegalArgumentException("Карта не охватывает Киев")
            }
            newCache=AndroidUtil.createTileCache(this,"kyiv-map-cache",
                mapView.model.displayModel.tileSize,1f,
                mapView.model.frameBufferModel.overdrawFactor)
            val newLayer=TileRendererLayer(newCache,newMap,mapView.model.mapViewPosition,AndroidGraphicFactory.INSTANCE)
            newLayer.setXmlRenderTheme(InternalRenderTheme.DEFAULT)

            baseMapLayer?.let { mapView.layerManager.layers.remove(it); it.onDestroy() }
            tileCache?.destroy()
            mapView.layerManager.layers.add(newLayer)
            baseMapLayer=newLayer; tileCache=newCache
            mapView.setZoomLevel(13.toByte())
            mapView.model.mapViewPosition.setCenter(LatLong(50.4501,30.5234))
            mapView.layerManager.redrawLayers()
            status.text="Офлайн-карта загружена: ${file.name}"
            return true
        } catch(e:Exception){
            if (newMap != null && newMap !== baseMapLayer?.mapDataStore) newMap.close()
            newCache?.destroy()
            status.text="Не удалось открыть .map: ${e.message ?: "проверьте формат файла"}"
            return false
        }
    }

    private fun askDestination(){
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val lat=EditText(this).apply{hint="Широта, например 50.4501"}
        val lon=EditText(this).apply{hint="Долгота, например 30.5234"}
        box.addView(lat);box.addView(lon)
        AlertDialog.Builder(this).setTitle("Координаты назначения").setView(box)
            .setPositiveButton("Построить"){_,_->
                val la=lat.text.toString().toDoubleOrNull();val lo=lon.text.toString().toDoubleOrNull()
                val e=estimated
                if(la!=null&&lo!=null&&e!=null) buildRoute(e.latitude,e.longitude,la,lo)
                else status.text="Нужны текущая позиция и корректные координаты"
            }.setNegativeButton("Отмена",null).show()
    }

    private fun buildRoute(fl:Double,fo:Double,tl:Double,to:Double){
        status.text="Расчёт офлайн-маршрута…"
        CoroutineScope(Dispatchers.Main).launch{
            val xml=brouter?.route(fl,fo,tl,to)
            if(xml==null){status.text="BRouter не подключён. Установите BRouter с офлайн-сегментами.";return@launch}
            val r=GpxParser.parse(xml)
            if(r.size<2){status.text="BRouter не вернул маршрут";return@launch}
            route=r;matcher=RouteMatcher(route)
            drawRoute();status.text="Маршрут построен: ${route.size} точек"
        }
    }

    private fun drawRoute(){
        routeLayer?.let{mapView.layerManager.layers.remove(it)}
        val line=Polyline(Paint().apply{color=0xff00a000.toInt();strokeWidth=8f},AndroidGraphicFactory.INSTANCE)
        line.latLongs=route.toMutableList();routeLayer=line;mapView.layerManager.layers.add(line);mapView.invalidate()
    }

    private suspend fun autonomousProbe(){
        val e=estimated ?: return
        val h=bearing
        if(h.isNaN() || brouter==null) return
        val candidates=doubleArrayOf(-60.0,-30.0,0.0,30.0,60.0)
        val results=mutableListOf<RoadCandidate>()
        for(delta in candidates){
            val hh=(h+delta+360.0)%360.0
            val dist=180.0
            val la=e.latitude + dist*cos(Math.toRadians(hh))/111320.0
            val lo=e.longitude + dist*sin(Math.toRadians(hh))/(111320.0*cos(Math.toRadians(e.latitude)))
            val xml=brouter!!.route(e.latitude,e.longitude,la,lo)
            if(xml!=null){
                val r=GpxParser.parse(xml)
                AutonomousRoadMatcher.score(r,e.latitude,e.longitude,h)?.let{results.add(it)}
            }
        }
        val best=results.minByOrNull{it.headingError*4.0 + it.distanceToStart/10.0}
        if(best!=null && best.headingError<65.0 && best.points.size>1){
            lastMatched=best.points
            matcher=RouteMatcher(best.points)
            val mm=matcher!!.nearest(e.latitude,e.longitude)
            if(mm!=null && mm.distanceM<60){
                e.latitude=mm.point.latitude
                e.longitude=mm.point.longitude
                status.text="АВТО-MATCH: дорога найдена | ошибка курса ${best.headingError.roundToInt()}°"
                redraw()
            }
        }
    }

    private fun connectObd(){
        val a=BluetoothAdapter.getDefaultAdapter()
        if(a==null){status.text="Bluetooth недоступен";return}
        if(Build.VERSION.SDK_INT>=31&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            pendingObdPermission=true
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT),21);return
        }
        val d=a.bondedDevices.firstOrNull{it.name?.contains("OBD",true)==true||it.name?.contains("ELM",true)==true}
        if(d==null){status.text="Спаренный OBD/ELM327 не найден";return}
        obd?.close()
        obd=ObdSpeedService({v->runOnUiThread{speed=v;lastSpeedUpdateMs=System.currentTimeMillis()}},{x->runOnUiThread{status.text=x}})
        obd!!.connect(d)
    }

    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        when(requestCode){
            10 -> if(grantResults.isNotEmpty() && grantResults[0]==PackageManager.PERMISSION_GRANTED) startGnss()
                 else status.text="Дозвіл на геолокацію не надано — GNSS недоступний"
            21 -> {
                val granted=grantResults.isNotEmpty() && grantResults[0]==PackageManager.PERMISSION_GRANTED
                if(granted && pendingObdPermission) connectObd()
                else status.text="Дозвіл Bluetooth не надано — OBD недоступний"
                pendingObdPermission=false
            }
        }
    }

    private fun startGnss(){
        if(ActivityCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)return
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,500,0.5f,this)
    }
    override fun onLocationChanged(l:Location){
        estimated=Location(l)
        val fixTime=System.currentTimeMillis()
        if(l.hasSpeed() && (!l.hasAccuracy() || l.accuracy <= 50f)) { speed=l.speed.toDouble(); lastSpeedUpdateMs=fixTime }
        // Only accept course-over-ground from a reasonably good moving GNSS fix.
        if(l.hasBearing() && l.hasSpeed() && l.speed > 2.0f && (!l.hasAccuracy() || l.accuracy <= 30f)) {
            bearing=l.bearing.toDouble(); lastBearingUpdateMs=fixTime
            // Align phone-relative yaw with the vehicle's GNSS course while GNSS is reliable.
            if (latestAzimuth != null) motionTracker.calibrate(latestAzimuth!!, bearing, fixTime)
            else pendingCourseCalibration = true
        }
        lastGnssUpdateMs=fixTime; gnssLostAt=0; estimatedErrorM=if(l.hasAccuracy()) l.accuracy.toDouble() else 15.0
        points.add(LatLong(l.latitude,l.longitude));status.text="GNSS OK | ${(speed*3.6).roundToInt()} км/ч | ±${estimatedErrorM.roundToInt()} м";redraw()
    }
    override fun onSensorChanged(event:SensorEvent?) {
        event ?: return
        val now = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                val matrix = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                val azimuth = Math.toDegrees(orientation[0].toDouble())
                latestAzimuth = (azimuth + 360.0) % 360.0
                motionTracker.onAzimuth(latestAzimuth!!, now)
                if (pendingCourseCalibration && lastBearingUpdateMs > 0L && now-lastBearingUpdateMs <= 3000L && !bearing.isNaN()) {
                    motionTracker.calibrate(latestAzimuth!!, bearing, now)
                    pendingCourseCalibration = false
                }
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> if (event.values.size >= 3) {
                motionTracker.onLinearAcceleration(event.values[0], event.values[1], event.values[2], now)
            }
        }
    }

    override fun onAccuracyChanged(sensor:Sensor?, accuracy:Int) {}

    private fun redraw(){
        val e=estimated?:return
        marker?.let{mapView.layerManager.layers.remove(it)}
        val bmp=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888);val c=Canvas(bmp);val p=Paint(true);p.color=0xffff3030.toInt();c.drawCircle(24f,24f,16f,p)
        marker=Marker(LatLong(e.latitude,e.longitude),AndroidGraphicFactory.convertToBitmap(bmp),Point(24,24));mapView.layerManager.layers.add(marker)
        mapView.model.mapViewPosition.setCenter(LatLong(e.latitude,e.longitude));mapView.invalidate()
    }
    override fun onProviderDisabled(p:String){if(p==LocationManager.GPS_PROVIDER){gnssLostAt=System.currentTimeMillis();status.text="GNSS потерян"}}
    override fun onProviderEnabled(p:String){}
    override fun onStatusChanged(p:String?,s:Int,e:Bundle?){}
    override fun onPause(){
        sensorManager.unregisterListener(this)
        super.onPause();mapView.onPause()
    }
    override fun onResume(){
        super.onResume();mapView.onResume()
        if (::sensorManager.isInitialized) {
            rotationSensor?.let { sensorManager.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) }
            accelerationSensor?.let { sensorManager.registerListener(this,it,SensorManager.SENSOR_DELAY_NORMAL) }
        }
    }
    override fun onDestroy(){handler.removeCallbacks(ticker);obd?.close();brouter?.close();mapView.destroyAll();AndroidGraphicFactory.clearResourceMemoryCache();super.onDestroy()}
}
