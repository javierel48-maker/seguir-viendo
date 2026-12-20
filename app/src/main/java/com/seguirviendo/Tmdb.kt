package com.seguirviendo
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Tmdb {
    class Hit(val id: Int, val title: String, val english: String, val year: String, val tv: Boolean, val poster: String?) { var es: String = "" }   // v51: es = título en castellano (si TMDB lo dio)

    private fun toHits(arr: org.json.JSONArray?, forced: String?, out: LinkedHashMap<String, Hit>, lang: String = "en-US") {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val mt = forced ?: o.optString("media_type")
            if (mt != "movie" && mt != "tv") continue
            val eng = o.optString(if (mt == "movie") "title" else "name")
            val orig = o.optString(if (mt == "movie") "original_title" else "original_name")
            val title = if (orig.isBlank() || orig.any { it.isLetter() && it.code > 0x24F }) eng else orig
            val date = o.optString(if (mt == "movie") "release_date" else "first_air_date")
            val pp = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
            val id = o.getInt("id")
            val k = mt + id
            if (!out.containsKey(k)) out[k] = Hit(id, title, eng, date.take(4), mt == "tv", pp?.let { "https://image.tmdb.org/t/p/w342$it" })
            if (lang == "es-AR") out[k]?.es = eng
        }
    }

    // Busca en inglés y en castellano. Si al final escribís un año (ej. "La Casa 2026") lo usa como filtro y no como parte del nombre.
    fun search(key: String, q: String): List<Hit> {
        val m = Regex("^(.*\\S)\\s+((?:19|20)\\d\\d)$").find(q.trim())
        val base = m?.groupValues?.get(1) ?: q.trim()
        val year = m?.groupValues?.get(2)
        val out = LinkedHashMap<String, Hit>()
        var err: Exception? = null
        for (lang in listOf("en-US", "es-AR")) {
            try {
                val e = Uri.encode(base)
                if (year != null) {
                    toHits(getJson(key, "/search/movie?include_adult=false&query=$e&year=$year", lang).optJSONArray("results"), "movie", out, lang)
                    toHits(getJson(key, "/search/tv?include_adult=false&query=$e&first_air_date_year=$year", lang).optJSONArray("results"), "tv", out, lang)
                } else {
                    val j = getJson(key, "/search/multi?include_adult=false&query=$e", lang)
                    toHits(j.optJSONArray("results") ?: throw Exception(j.optString("status_message", "Error de TMDB")), null, out, lang)
                }
            } catch (x: Exception) { err = x }
        }
        if (out.isEmpty() && year != null) return search(key, base)   // el año no dio nada: busca sin él
        if (out.isEmpty() && err != null) throw err
        return out.values.take(30)
    }

    private fun getJson(key: String, path: String, lang: String = "en-US"): JSONObject {
        val bearer = key.length > 60
        val u = "https://api.themoviedb.org/3$path" + (if (path.contains("?")) "&" else "?") + "language=" + lang + (if (bearer) "" else "&api_key=" + Uri.encode(key))
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        val txt = (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText()
        return JSONObject(txt)
    }

    private fun str(j: JSONObject, k: String): String = j.optString(k).let { if (it == "null") "" else it }

    class Info(val runtime: Int, val year: String)

    // Película: minutos y año. Serie: minutos de los capítulos que más se repiten (sin contar especiales largos) y período de años.
    fun info(key: String, id: Int, tv: Boolean): Info {
        val j = getJson(key, "/" + (if (tv) "tv" else "movie") + "/" + id)
        if (!tv) return Info(j.optInt("runtime", 0), str(j, "release_date").take(4))
        val first = str(j, "first_air_date").take(4)
        val last = str(j, "last_air_date").take(4)
        val going = str(j, "status") == "Returning Series" || j.optBoolean("in_production")
        val yr = if (first.isBlank()) "" else if (going || last.isBlank() || last == first) first else "$first-$last"
        val vals = ArrayList<Int>()
        j.optJSONArray("episode_run_time")?.let { a -> for (i in 0 until a.length()) if (a.getInt(i) > 0) vals.add(a.getInt(i)) }
        if (vals.isEmpty()) {
            try {
                val eps = getJson(key, "/tv/$id/season/1").optJSONArray("episodes")
                if (eps != null) for (i in 0 until eps.length()) { val r = eps.getJSONObject(i).optInt("runtime", 0); if (r > 0) vals.add(r) }
            } catch (e: Exception) { }
        }
        if (vals.isEmpty()) { val r = j.optJSONObject("last_episode_to_air")?.optInt("runtime", 0) ?: 0; if (r > 0) vals.add(r) }
        val rt = vals.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
        return Info(rt, yr)
    }

    // Título en castellano (Argentina). id: código de IMDb (tt...) o el de una caja manual (mt123 / mm123). null = no hay.
    fun spanishTitle(key: String, id: String, movie: Boolean): String? {
        var tmdbId = 0; var tv = !movie
        if (id.startsWith("tt")) {
            val j = getJson(key, "/find/$id?external_source=imdb_id")
            val o = j.optJSONArray(if (movie) "movie_results" else "tv_results")?.optJSONObject(0) ?: return null
            tmdbId = o.getInt("id")
        } else {
            tmdbId = id.substring(2).toIntOrNull() ?: return null
            tv = id.startsWith("mt")
        }
        val j = getJson(key, "/" + (if (tv) "tv" else "movie") + "/" + tmdbId, "es-AR")
        val t = str(j, if (tv) "name" else "title")
        return t.ifBlank { null }
    }

    // Código de TMDB de un título: de Stremio (tt…) o agregado a mano (mm/mt + número). Si no está como lo marca Stremio, prueba con el otro tipo.
    // v51: títulos de Stremio que TMDB no relaciona por su código y que la app unió sola por el nombre (se llena desde Sync.run).
    @Volatile var linkOf: ((String) -> Pair<Int, Boolean>?)? = null

    // v51: busca por nombre y devuelve el título solo si hay UNA única coincidencia exacta del mismo tipo (si hay dudas, no une nada).
    fun uniqueByName(key: String, name: String, tv: Boolean): Hit? {
        val low = name.lowercase().trim()
        if (low.length < 2) return null
        val hits = search(key, name).filter { it.tv == tv && (it.title.lowercase().trim() == low || it.english.lowercase().trim() == low || it.es.lowercase().trim() == low) }
        return if (hits.size == 1) hits[0] else null
    }

    fun tmdbIdOf(key: String, id: String, tv: Boolean): Pair<Int, Boolean>? {
        linkOf?.invoke(id)?.let { return it }
        if (id.startsWith("mm")) return id.substring(2).toIntOrNull()?.let { it to false }
        if (id.startsWith("mt")) return id.substring(2).toIntOrNull()?.let { it to true }
        if (!id.startsWith("tt")) return null
        val j = getJson(key, "/find/$id?external_source=imdb_id")
        j.optJSONArray(if (tv) "tv_results" else "movie_results")?.optJSONObject(0)?.let { return it.getInt("id") to tv }
        j.optJSONArray(if (tv) "movie_results" else "tv_results")?.optJSONObject(0)?.let { return it.getInt("id") to !tv }
        return null
    }

    // Año (o período) de un título de Stremio a partir de su código de IMDb. "" = TMDB no lo tiene.
    fun yearForImdb(key: String, imdb: String, tv: Boolean): String {
        val r = tmdbIdOf(key, imdb, tv) ?: return ""
        return info(key, r.first, r.second).year
    }

    class Pic(val url: String, val label: String, val es: Boolean)

    private fun picsOf(key: String, id: Int, tv: Boolean): List<Pic> {
        val j = getJson(key, "/" + (if (tv) "tv" else "movie") + "/" + id + "/images?include_image_language=es,en,null,fr,de,it,pt,ja,ru")
        val arr = j.optJSONArray("posters") ?: return emptyList()
        val es = ArrayList<Pic>(); val en = ArrayList<Pic>(); val nl = ArrayList<Pic>(); val ot = ArrayList<Pic>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val fp = o.optString("file_path"); if (fp.isBlank() || fp == "null") continue
            val lg = o.optString("iso_639_1").let { if (it == "null") "" else it }
            val url = "https://image.tmdb.org/t/p/w342$fp"
            when (lg) {
                "es" -> es.add(Pic(url, "Español " + (es.size + 1), true))
                "en" -> en.add(Pic(url, "Inglés " + (en.size + 1), false))
                "" -> nl.add(Pic(url, "Sin texto " + (nl.size + 1), false))
                else -> ot.add(Pic(url, "Otro idioma " + (ot.size + 1), false))   // v51: si solo hay carátulas en otro idioma, igual se ofrecen
            }
        }
        return es.take(8) + en.take(6) + nl.take(3) + ot.take(4)
    }

    // Todas las carátulas que ofrece TMDB para un título (castellano primero).
    fun posters(key: String, id: String, tv: Boolean): List<Pic> {
        val r = tmdbIdOf(key, id, tv) ?: return emptyList()
        return picsOf(key, r.first, r.second)
    }

    // Carátula en castellano. "" = TMDB no tiene una en castellano (respuesta firme); si falla la red tira excepción.
    fun posterEs(key: String, id: String, tv: Boolean): String {
        val r = tmdbIdOf(key, id, tv) ?: return ""
        return picsOf(key, r.first, r.second).firstOrNull { it.es }?.url ?: ""
    }

    // v49: carátula de un título ya vinculado (por su código de TMDB). "" = TMDB todavía no tiene imagen; si falla la red tira excepción.
    fun posterPath(key: String, id: Int, tv: Boolean): String {
        val j = getJson(key, "/" + (if (tv) "tv" else "movie") + "/" + id)
        val pp = str(j, "poster_path")
        return if (pp.isBlank()) "" else "https://image.tmdb.org/t/p/w342$pp"
    }

    fun keyWorks(key: String): Boolean = try { getJson(key, "/configuration").has("images") } catch (e: Exception) { false }
}
