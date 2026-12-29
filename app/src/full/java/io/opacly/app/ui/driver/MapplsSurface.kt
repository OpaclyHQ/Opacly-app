package io.opacly.app.ui.driver

import android.content.Context
import com.mappls.sdk.geojson.Feature
import com.mappls.sdk.geojson.FeatureCollection
import com.mappls.sdk.geojson.Point
import com.mappls.sdk.maps.MapView
import com.mappls.sdk.maps.MapplsMap
import com.mappls.sdk.maps.OnMapReadyCallback
import com.mappls.sdk.maps.camera.CameraUpdateFactory
import com.mappls.sdk.maps.geometry.LatLng
import com.mappls.sdk.maps.style.layers.CircleLayer
import com.mappls.sdk.maps.style.layers.PropertyFactory
import com.mappls.sdk.maps.style.sources.GeoJsonSource

private const val SOURCE = "opacly-facilities"
private const val LAYER = "opacly-parking"
private const val FACILITY_ID = "facilityId"

internal fun FacilityPin.feature(): Feature =
    Feature.fromGeometry(Point.fromLngLat(point.longitude, point.latitude)).apply {
        addStringProperty(FACILITY_ID, this@feature.id)
    }

internal fun List<Feature>.facilityId(): String? = firstOrNull()?.getStringProperty(FACILITY_ID)

internal fun createPlatformMapSurface(context: Context): ExploreMapSurface = MapplsSurface(context)

internal class MapplsSurface(context: Context) : ExploreMapSurface, OnMapReadyCallback {
    override val view = MapView(context)
    private var map: MapplsMap? = null
    private var pins = emptyList<FacilityPin>()
    private var ready: (() -> Unit)? = null
    private var failure: (() -> Unit)? = null
    private var select: ((String?) -> Unit)? = null
    private val loadError = MapView.OnDidFailLoadingMapListener { failure?.invoke() }
    private val styleLoaded = MapView.OnDidFinishLoadingStyleListener { render() }
    private val click = MapplsMap.OnMapClickListener { position ->
        withActiveMap { current ->
            val pixel = current.projection.toScreenLocation(position)
            select?.invoke(current.queryRenderedFeatures(pixel, LAYER).facilityId())
        }
        true
    }

    override fun create(onReady: () -> Unit, onFailure: () -> Unit, onSelect: (String?) -> Unit) {
        ready = onReady
        failure = onFailure
        select = onSelect
        view.addOnDidFailLoadingMapListener(loadError)
        view.addOnDidFinishLoadingStyleListener(styleLoaded)
        view.onCreate(null)
        view.getMapAsync(this)
    }

    override fun onMapReady(mapplsMap: MapplsMap) {
        if (failure == null) return
        map = mapplsMap
        withActiveMap { it.addOnMapClickListener(click) }
        render()
    }

    override fun onMapError(code: Int, message: String?) {
        failure?.invoke()
    }

    // Style loading and tap callbacks run outside the host's lifecycle calls.
    private inline fun withActiveMap(action: (MapplsMap) -> Unit) {
        try {
            action(map ?: return)
        } catch (_: Exception) {
            failure?.invoke()
        } catch (_: LinkageError) {
            failure?.invoke()
        }
    }

    private fun render() = withActiveMap { current ->
        current.getStyle { style ->
            withActiveMap {
                val data = FeatureCollection.fromFeatures(pins.map { it.feature() })
                val source = style.getSource(SOURCE) as? GeoJsonSource
                if (source == null) {
                    style.addSource(GeoJsonSource(SOURCE, data))
                    val layer = CircleLayer(LAYER, SOURCE)
                    layer.setProperties(
                        PropertyFactory.circleColor(0xFF4D3280.toInt()),
                        PropertyFactory.circleRadius(10f),
                        PropertyFactory.circleStrokeColor(0xFFD5F329.toInt()),
                        PropertyFactory.circleStrokeWidth(2.5f)
                    )
                    style.addLayer(layer)
                } else {
                    source.setGeoJson(data)
                }
                ready?.invoke()
                ready = null
            }
        }
    }

    override fun markers(pins: List<FacilityPin>) {
        this.pins = pins
        render()
    }

    override fun move(point: MapPoint) {
        val target = LatLng(point.latitude, point.longitude)
        checkNotNull(map).moveCamera(CameraUpdateFactory.newLatLngZoom(target, 15.0))
    }

    override fun start() { view.onStart() }
    override fun resume() { view.onResume() }
    override fun pause() { view.onPause() }
    override fun stop() { view.onStop() }
    override fun lowMemory() { view.onLowMemory() }

    override fun destroy() {
        val current = map
        map = null
        ready = null
        failure = null
        select = null
        pins = emptyList()
        try {
            current?.removeOnMapClickListener(click)
            view.removeOnDidFailLoadingMapListener(loadError)
            view.removeOnDidFinishLoadingStyleListener(styleLoaded)
        } finally {
            view.onDestroy()
        }
    }
}
