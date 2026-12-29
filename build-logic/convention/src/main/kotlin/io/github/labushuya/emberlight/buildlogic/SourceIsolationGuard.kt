package io.github.labushuya.emberlight.buildlogic

/**
 * Quelltext-Sperre für `share:server` (ADR 0012): Der Server darf keine Medien- oder Speicherzugriffe der Galerie
 * enthalten, auch nicht ohne Abhängigkeit (z. B. über `ContentResolver` oder Berechtigungen auf geteilte Medien).
 *
 * Reine Funktion ohne Gradle-Abhängigkeiten. Eingabe: Dateiname (relativ) zu seinen Zeilen. Ausgabe: je Treffer eine
 * Zeile im Format `datei:zeile: Token`. Ein Treffer ist ein Vorkommen des Tokens als Teilstring der Zeile, nachdem
 * die ausdrücklich erlaubten Formen aus der Zeile entfernt sind.
 */
object SourceIsolationGuard {
    fun findViolations(
        filesWithLines: Map<String, List<String>>,
        forbiddenTokens: Collection<String>,
        allowedForms: Collection<String> = emptyList(),
    ): List<String> =
        buildList {
            for ((file, lines) in filesWithLines.toSortedMap()) {
                lines.forEachIndexed { index, original ->
                    val line = allowedForms.fold(original) { rest, form -> rest.replace(form, " ") }
                    forbiddenTokens
                        .filter { line.contains(it) }
                        .distinct()
                        .sorted()
                        .forEach { token -> add("$file:${index + 1}: $token") }
                }
            }
        }
}
