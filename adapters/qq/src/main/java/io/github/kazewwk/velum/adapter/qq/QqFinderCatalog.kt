package io.github.kazewwk.velum.adapter.qq

import io.github.kazewwk.velum.manager.api.HostApp
import io.github.kazewwk.velum.manager.data.FinderCatalog

object QqFinderCatalog : FinderCatalog {
    private val qq = FinderCatalog.FinderSet(
        QqFinders.VERSION,
        QqFinders.queries.map { query ->
            FinderCatalog.Finder(query.key, "${query.region} · ${query.key.removePrefix("qq.")}", query.candidates)
        },
        apkFingerprint = { version, _, files -> QqFingerprint.calculate(version, files.first()) },
    )

    override fun forHost(app: HostApp): FinderCatalog.FinderSet =
        if (app.packageName == QqFinders.PACKAGE) qq else FinderCatalog.Empty.forHost(app)
}
