package com.scalari.fichiers.data.docs

/**
 * Livres EPUB : les chapitres sont servis tels quels depuis l'archive (avec leur CSS et leurs images),
 * avec une barre « Précédent / Sommaire / Suivant » ajoutée en haut et en bas de chaque chapitre.
 */
object EpubConverter {

    private class Chapter(val path: String, var title: String?)

    fun convert(zip: ZipSource, title: String): RenderedDoc {
        val opf = zip.open("META-INF/container.xml")?.use { input ->
            val p = newXmlParser(input)
            var found: String? = null
            p.walk(onStart = { if (it == "rootfile" && found == null) found = p.attr("full-path") }, onEnd = {})
            found
        } ?: throw DocumentException("Livre EPUB illisible (container.xml absent)")
        if (!zip.exists(opf)) throw DocumentException("Livre EPUB illisible ($opf absent)")

        val manifest = HashMap<String, Pair<String, String>>() // id → (chemin, type)
        val spine = ArrayList<String>()
        var bookTitle: String? = null
        var ncxId: String? = null
        var navPath: String? = null
        zip.open(opf)!!.use { input ->
            val p = newXmlParser(input)
            var inTitle = false
            p.walk(
                onStart = { tag ->
                    when (tag) {
                        "item" -> {
                            val id = p.attr("id")
                            val href = p.attr("href")
                            if (id != null && href != null) {
                                val path = resolvePath(opf, decodeUrlPath(href))
                                manifest[id] = path to (p.attr("media-type") ?: "")
                                if (p.attr("properties")?.split(' ')?.contains("nav") == true) navPath = path
                            }
                        }
                        "spine" -> ncxId = p.attr("toc")
                        "itemref" -> if (p.attr("linear") != "no") p.attr("idref")?.let { spine += it }
                        "title" -> if (bookTitle == null) inTitle = true
                    }
                },
                onEnd = { if (it == "title") inTitle = false },
                onText = { if (inTitle) bookTitle = (bookTitle ?: "") + it },
            )
        }
        val chapters = spine.mapNotNull { manifest[it] }
            .filter { (_, type) -> type.contains("html") || type.isEmpty() }
            .map { Chapter(it.first, null) }
        if (chapters.isEmpty()) throw DocumentException("Livre EPUB sans chapitre lisible")

        // Titres du sommaire (EPUB 3 nav, sinon EPUB 2 toc.ncx).
        val titles = HashMap<String, String>()
        navPath?.let { readNav(zip, it, titles) }
        if (titles.isEmpty()) ncxId?.let { manifest[it]?.first }?.let { readNcx(zip, it, titles) }
        chapters.forEach { it.title = titles[it.path] }

        val name = bookTitle?.trim()?.takeIf { it.isNotEmpty() } ?: title
        val index = buildIndex(name, chapters)
        val byPath = chapters.withIndex().associate { (i, c) -> c.path to i }

        return RenderedDoc(
            startPath = chapters.first().path,
            resolver = { path ->
                val clean = decodeUrlPath(path.substringBefore('#').substringBefore('?'))
                when {
                    clean == INDEX -> DocResource("text/html", index.toByteArray(Charsets.UTF_8))
                    byPath.containsKey(clean) -> zip.bytes(clean)?.let { raw ->
                        val i = byPath.getValue(clean)
                        DocResource(mimeForPath(clean).takeIf { it.contains("html") } ?: "application/xhtml+xml",
                            decorate(raw.toString(Charsets.UTF_8), chapters, i).toByteArray(Charsets.UTF_8))
                    }
                    else -> zip.resource(clean)
                }
            },
            onClose = { zip.close() },
        )
    }

    private const val INDEX = "__sommaire__.html"

    private fun buildIndex(title: String, chapters: List<Chapter>): String {
        val sb = StringBuilder("<h1>").append(escapeHtml(title)).append("</h1><ol>")
        chapters.forEachIndexed { i, c ->
            sb.append("<li class=\"p\"><a href=\"").append(DOC_BASE).append(escapeHtml(encodePath(c.path))).append("\">")
                .append(escapeHtml(c.title ?: "Chapitre ${i + 1}")).append("</a></li>")
        }
        sb.append("</ol>")
        return htmlPage(title, sb)
    }

    /** Ajoute la barre de navigation et une feuille de style minimale (marges, images adaptées à l'écran). */
    private fun decorate(xhtml: String, chapters: List<Chapter>, i: Int): String {
        val nav = StringBuilder("<div style=\"display:flex;justify-content:space-between;gap:8px;font:14px sans-serif;margin:10px 0\">")
        fun link(label: String, href: String?) {
            if (href == null) nav.append("<span style=\"opacity:.35\">").append(label).append("</span>")
            else nav.append("<a style=\"color:#2f5bea;text-decoration:none\" href=\"").append(href).append("\">").append(label).append("</a>")
        }
        link("‹ Précédent", chapters.getOrNull(i - 1)?.let { DOC_BASE + escapeHtml(encodePath(it.path)) })
        link("Sommaire (${i + 1}/${chapters.size})", DOC_BASE + INDEX)
        link("Suivant ›", chapters.getOrNull(i + 1)?.let { DOC_BASE + escapeHtml(encodePath(it.path)) })
        nav.append("</div>")
        val style = "<style>body{padding:0 14px 30px !important;line-height:1.5;word-wrap:break-word}img,svg{max-width:100% !important;height:auto !important}</style>" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"/>"
        var s = xhtml
        val head = Regex("</head\\s*>", RegexOption.IGNORE_CASE).find(s)
        if (head != null) s = s.substring(0, head.range.first) + style + s.substring(head.range.first)
        val bodyOpen = Regex("<body[^>]*>", RegexOption.IGNORE_CASE).find(s)
        if (bodyOpen != null) s = s.substring(0, bodyOpen.range.last + 1) + nav + s.substring(bodyOpen.range.last + 1)
        val bodyClose = Regex("</body\\s*>", RegexOption.IGNORE_CASE).findAll(s).lastOrNull()
        if (bodyClose != null) s = s.substring(0, bodyClose.range.first) + nav + s.substring(bodyClose.range.first)
        return s
    }

    private fun encodePath(path: String): String = path.split('/').joinToString("/") { seg ->
        java.net.URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
    }

    private fun readNav(zip: ZipSource, navPath: String, titles: MutableMap<String, String>) {
        val input = zip.open(navPath) ?: return
        input.use {
            runCatching {
                val p = newXmlParser(it)
                var href: String? = null
                val text = StringBuilder()
                p.walk(
                    onStart = { tag -> if (tag == "a") { href = p.attr("href"); text.setLength(0) } },
                    onEnd = { tag ->
                        if (tag == "a") {
                            val h = href
                            if (h != null) {
                                val path = resolvePath(navPath, decodeUrlPath(h.substringBefore('#')))
                                val t = text.toString().trim().replace(Regex("\\s+"), " ")
                                if (t.isNotEmpty() && !titles.containsKey(path)) titles[path] = t
                            }
                            href = null
                        }
                    },
                    onText = { t -> if (href != null) text.append(t) },
                )
            }
        }
    }

    private fun readNcx(zip: ZipSource, ncxPath: String, titles: MutableMap<String, String>) {
        val input = zip.open(ncxPath) ?: return
        input.use {
            runCatching {
                val p = newXmlParser(it)
                var label = StringBuilder()
                var inText = false
                var pending: String? = null
                p.walk(
                    onStart = { tag ->
                        when (tag) {
                            "navPoint" -> { label = StringBuilder(); pending = null }
                            "text" -> inText = true
                            "content" -> p.attr("src")?.let { src ->
                                val path = resolvePath(ncxPath, decodeUrlPath(src.substringBefore('#')))
                                val t = label.toString().trim()
                                if (t.isNotEmpty() && !titles.containsKey(path)) titles[path] = t
                                pending = path
                            }
                        }
                    },
                    onEnd = { tag -> if (tag == "text") inText = false },
                    onText = { t -> if (inText && pending == null) label.append(t) },
                )
            }
        }
    }
}
