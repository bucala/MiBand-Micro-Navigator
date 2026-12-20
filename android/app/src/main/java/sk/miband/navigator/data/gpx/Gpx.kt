package sk.miband.navigator.data.gpx

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import sk.miband.navigator.core.geo.LatLon
import java.io.InputStream
import java.io.OutputStream

/**
 * Minimalistický GPX 1.1 import/export bez závislostí (XmlPullParser je súčasť Androidu).
 * Pre bohatšie GPX (extensions, viac trackov, časy) zváž knižnicu io.jenetics:jpx.
 */
object Gpx {
    data class Track(val name: String?, val points: List<LatLon>)

    /** Načíta trkpt, a ak nie sú, rtept (trasy z plánovačov). */
    fun read(input: InputStream): Track {
        val p = Xml.newPullParser().apply { setInput(input, null) }
        val trk = ArrayList<LatLon>(); val rte = ArrayList<LatLon>()
        var name: String? = null
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) when (p.name) {
                "trkpt", "rtept" -> {
                    val ll = LatLon(p.getAttributeValue(null, "lat").toDouble(), p.getAttributeValue(null, "lon").toDouble())
                    if (p.name == "trkpt") trk += ll else rte += ll
                }
                "name" -> if (name == null) name = p.nextText()
            }
            ev = p.next()
        }
        return Track(name, trk.ifEmpty { rte })
    }

    fun write(out: OutputStream, name: String, points: List<LatLon>) {
        out.bufferedWriter().use { w ->
            w.write("""<?xml version="1.0" encoding="UTF-8"?>""" + "\n")
            w.write("""<gpx version="1.1" creator="MiBand Micro Navigator" xmlns="http://www.topografix.com/GPX/1/1">""" + "\n")
            w.write("<trk><name>${name.replace("&", "&amp;").replace("<", "&lt;")}</name><trkseg>\n")
            for (pt in points) w.write("""<trkpt lat="${pt.lat}" lon="${pt.lon}"/>""" + "\n")
            w.write("</trkseg></trk></gpx>\n")
        }
    }
}
