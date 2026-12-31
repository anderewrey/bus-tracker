// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.portal

import io.github.anderewrey.bustracker.net.ALERTS_PATH
import io.github.anderewrey.bustracker.net.BUS_FIELD
import io.github.anderewrey.bustracker.net.BusPlannerClient
import io.github.anderewrey.bustracker.net.INFO_PAGE
import io.github.anderewrey.bustracker.net.LOGIN
import io.github.anderewrey.bustracker.net.LOGIN_PASSWORD
import io.github.anderewrey.bustracker.net.LOGIN_USER
import io.github.anderewrey.bustracker.net.MAP_REFRESH
import io.github.anderewrey.bustracker.net.PAGE
import io.github.anderewrey.bustracker.net.POSITION_FIELD
import io.github.anderewrey.bustracker.net.SCHOOL_PAGE
import io.github.anderewrey.bustracker.net.STUDENTS_DDL
import io.github.anderewrey.bustracker.net.StopRow
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.rules.ExternalResource
import java.io.File
import java.net.URLDecoder
import java.security.KeyStore

/**
 * A made-up BusPlanner portal on this computer, answering like the real one (docs/PROTOCOL.md):
 * its login, the position of each child's bus, the day's notices and each child's stops. Tests change what it holds, then let the
 * app's own client talk to it. With [https], its address can be typed on the login screen, which refuses http.
 */
class FakePortal(private val https: Boolean = false) : ExternalResource() {
    private val server = MockWebServer()
    /** The app's own client, on this portal. */
    val client by lazy { BusPlannerClient("${if (https) "https" else "http"}://$HOST:${server.port}") }

    fun login() = client.login(USER, PASSWORD)

    /** The children on the account, each with where their bus is; null when BusPlanner has no vehicle. */
    var buses: Map<String, Pair<Double, Double>?> = mapOf(CHILD to (44.7384 to -63.3055))
    /** When the portal last heard from the buses. */
    var updated = "7:24:30 AM"
    var stops: List<StopRow> = emptyList()
    /** A child's own stops, when they aren't [stops]. */
    val stopsOf = HashMap<String, List<StopRow>>()
    /** The schools of the SchoolInfo page, each with where BusPlanner puts it. */
    var schools: Map<String, Pair<Double, Double>> = emptyMap()
    /** BusPlanner hears nothing more from the buses: it keeps giving this time. */
    var stuckAt: String? = null
    /** The rows of the Alerts page. */
    private val notices = ArrayList<JSONObject>()

    /** Posts a notice about [bus] now. The older ones stay on the page, below it. */
    fun postNotice(bus: String, action: String) =
        notices.add(0, JSONObject().put("RouteRun", bus).put("Action", action).put("CreateTime", "/Date(${System.currentTimeMillis()})/"))

    /** The next Refresh gets an answer with no update in it. */
    var refreshIsEmpty = false

    /** BusPlanner is down: it answers every request with an error. */
    var down = false
    /** The phone can't reach BusPlanner: the connection is cut before any answer. */
    var unreachable = false
    /** The parent changed the password on the portal: the one the app knows is refused. */
    var passwordChanged = false
    /** BusPlanner answers a login with "too many requests", whatever the password. */
    var tooManyLogins = false
    /** BusPlanner accepts a login, then answers its pages with an error. */
    var pagesDown = false
    /** The account the portal accepts. */
    var user = USER
    var password = PASSWORD

    /** How many times a login was refused. */
    var refusals = 0
        private set

    /** How many times a login was accepted. */
    var logins = 0
        private set
    private var session: String? = null

    /** The server forgets the login. */
    fun dropSession() {
        session = null
    }

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
        if (https) server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.start()
    }

    override fun after() = server.close()

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.target.substringBefore('?')
        val form = request.body?.utf8().orEmpty().split('&').filter { '=' in it }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val loggedIn = session != null && ".ASPXAUTH=$session" in request.headers["Cookie"].orEmpty()
        if (unreachable) return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        if (down) return MockResponse(code = 503)
        return when {
            path == LOGIN.substringBefore('?') -> if (request.method == "POST") login(form) else page("""<input name="$LOGIN_USER"><input name="$LOGIN_PASSWORD">""")
            // The real one answers without a login too.
            path == ALERTS_PATH -> MockResponse(body = "${noticesPage()}")
            !loggedIn -> redirect(LOGIN)
            pagesDown -> MockResponse(code = 503)
            path == INFO_PAGE -> page(children(form[STUDENTS_DDL]) + stopRows(form[STUDENTS_DDL] ?: buses.keys.first()))
            path == SCHOOL_PAGE && schools.isNotEmpty() -> page(schoolList(form[SCHOOL_LIST]))
            path == PAGE.substringBefore('?') -> if (MAP_REFRESH in form) refresh(form.getValue(STUDENTS_DDL)) else page(children(form[STUDENTS_DDL]))
            else -> MockResponse(code = 404)
        }
    }

    private fun login(form: Map<String, String>): MockResponse {
        if (tooManyLogins) return MockResponse(code = 429)
        if (passwordChanged || !form[LOGIN_USER].equals(user, ignoreCase = true) || form[LOGIN_PASSWORD] != password) {
            refusals++
            return page("The login was not accepted")
        }
        logins++
        session = "login$logins"
        return redirect(PAGE).newBuilder().addHeader("Set-Cookie", ".ASPXAUTH=$session; path=/").build()
    }

    private fun refresh(child: String): MockResponse {
        if (refreshIsEmpty) return page("")
        val bus = buses.getValue(child) ?: return MockResponse(body = delta("updatePanel", "Bulletin", "<span id=\"x_lblBulletin\">$NO_VEHICLE</span>"))
        val position = JSONArray().put(JSONObject().put("Latitude", bus.first).put("Longitude", bus.second))
        return MockResponse(body = delta("updatePanel", "Map", "<label>${stuckAt ?: updated}</label>".repeat(2)) + delta("hiddenField", BUS_FIELD, "$position"))
    }

    private fun noticesPage() = JSONObject().put("d", JSONObject().put("data", JSONArray(notices)))

    private fun children(selected: String? = null) = buses.keys.joinToString("", """<select name="$STUDENTS_DDL">""", "</select>") {
        "<option ${if (it == (selected ?: buses.keys.first())) "selected" else ""} value=\"$it\">A child</option>"
    }

    /** The list of schools, and once one is picked its position, as the real page writes it. */
    private fun schoolList(picked: String?) = schools.keys.joinToString("", "<select name=\"$SCHOOL_LIST\"><option value=\"\"></option>", "</select>") { "<option value=\"$it\">$it</option>" } +
        schools[picked]?.let { (lat, lon) -> "<input type=\"hidden\" name=\"hfSchoolPosition\" value=\"{^Position^:{^Latitude^:$lat,^Longitude^:$lon}}\">" }.orEmpty()

    private fun stopRows(child: String): String {
        val stops = stopsOf[child] ?: stops
        val positions = JSONArray(stops.filter { it.lat != null }.map {
            JSONObject().put("Time", it.time).put("Description", it.location).put("Latitude", "${it.lat}").put("Longitude", "${it.lon}")
        })
        return "<input type=\"hidden\" name=\"$POSITION_FIELD\" value='$positions'>" + stops.withIndex().joinToString("") { (i, s) ->
            fun label(name: String, text: String?) = "<span id=\"rpTransportation_rTransportation_${name}_$i\">${text.orEmpty()}</span>"
            label("lblStopType", s.stopType) + label("lblArrivalValue", s.time) + label("lblDetailLocationValue", s.location) + label("RunRouteInfo", s.route)
        }
    }

    private fun delta(kind: String, id: String, content: String) = "${content.length}|$kind|$id|$content|"
    private fun page(content: String) = MockResponse(body = "<html><body><form>$content</form></body></html>")
    private fun redirect(to: String) = MockResponse(code = 302).newBuilder().addHeader("Location", to).build()

    companion object {
        const val USER = "parent@example.com"
        const val PASSWORD = "made-up"
        const val CHILD = "child"
        private const val HOST = "127.0.0.1"
        private const val SCHOOL_LIST = "x\$cbSchool"
        private val certificate by lazy { HeldCertificate.Builder().addSubjectAlternativeName(HOST).build() }

        /** The list of certificates that makes a phone trust the portal's. Not PKCS12: without a password, it would read as empty. */
        val trusted: File by lazy {
            val list = KeyStore.getInstance("JKS").apply {
                load(null, null)
                setCertificateEntry("portal", certificate.certificate)
            }
            File.createTempFile("portal", ".jks").apply {
                deleteOnExit()
                outputStream().use { list.store(it, CharArray(0)) }
            }
        }
        const val NO_VEHICLE = "Information about the vehicle is unavailable at this time."
    }
}
