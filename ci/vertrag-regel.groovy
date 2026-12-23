// Karte 2908: Die -api hat eine eigene, feste Version und bekommt nur bei geändertem Vertrag eine neue.
// Läuft in validate jedes Moduls (gmavenplus, Wurzel-POM), also in PR-Bau, dev-push und Release.
//  1. -api: <version> steht fest im eigenen POM. Liegt diese Version in Reposilite, muss der Vertrag gleich sein:
//     alle Dateien unter src/main (Signaturen, default-Methoden, DTO-Felder, auch Kommentare: im Zweifel neue Version)
//     und die Abhängigkeiten des POM (ohne test).
//  2. Übrige Module: die -api dieses Repos genau in dieser Version, sonst bauten sie gegen den alten Vertrag.
import java.util.zip.ZipInputStream
import org.apache.maven.model.io.xpp3.MavenXpp3Reader
import org.apache.maven.plugin.MojoFailureException

if (project.packaging == 'pom') {
    return
}
if (!project.artifactId.endsWith('-api')) {
    session.allProjects.findAll { it.artifactId.endsWith('-api') }.each { api ->
        def falsch = project.dependencies.find { it.artifactId == api.artifactId && it.version != api.version }
        if (falsch) {
            throw new MojoFailureException("Vertrags-Regel (Karte 2908): ${project.artifactId} bezieht ${api.artifactId}:${falsch.version}, im Repo steht ${api.version} -> <version>${api.version}</version>")
        }
    }
    return
}
def v = project.originalModel.version
if (!(v ==~ /\d+\.\d+\.\d+/)) {
    throw new MojoFailureException("Vertrags-Regel (Karte 2908): ${project.artifactId} braucht eine eigene feste <version> X.Y.Z im POM (ist: ${v ?: 'vom Parent geerbt'})")
}
if (session.offline) {
    log.warn("Vertrags-Regel: offline, ${project.artifactId} ${v} nicht mit Reposilite verglichen")
    return
}
def basis = "${System.getenv('REPOSILITE_BASIS') ?: 'https://maven.plaintext.ch/releases'}/${project.groupId.replace('.', '/')}/${project.artifactId}"
// null = 404; jeder andere Fehler bricht den Bau ab (ohne Vergleich keine Freigabe)
def hole = { String pfad ->
    def c = new URI("${basis}/${pfad}").toURL().openConnection()
    c.connectTimeout = 30000
    c.readTimeout = 30000
    if (c.responseCode == 404) {
        return null
    }
    if (c.responseCode != 200) {
        throw new MojoFailureException("Vertrags-Regel (Karte 2908): HTTP ${c.responseCode} für ${basis}/${pfad}")
    }
    c.inputStream.withCloseable { it.bytes }
}
def pom = hole("${v}/${project.artifactId}-${v}.pom")
if (pom == null) {
    log.info("Vertrags-Regel: ${project.artifactId} ${v} ist neu, das nächste Release veröffentlicht sie")
    return
}
def quellen = hole("${v}/${project.artifactId}-${v}-sources.jar")
if (quellen == null) {
    throw new MojoFailureException("Vertrags-Regel (Karte 2908): ${project.artifactId}-${v}-sources.jar fehlt in Reposilite")
}
def alt = [:]
new ZipInputStream(new ByteArrayInputStream(quellen)).withCloseable { z ->
    for (def e = z.nextEntry; e != null; e = z.nextEntry) {
        if (!e.directory && !(e.name ==~ '(META-INF/MANIFEST\\.MF|META-INF/maven/.*|META-INF/plaintext-doku/.*)')) {
            alt[e.name] = z.readAllBytes().encodeHex().toString()
        }
    }
}
def neu = [:]
['java', 'resources'].collect { new File(project.basedir, "src/main/${it}") }.findAll { it.directory }.each { w ->
    w.eachFileRecurse(groovy.io.FileType.FILES) { neu[w.toPath().relativize(it.toPath()).toString().replace('\\', '/')] = it.bytes.encodeHex().toString() }
}
// ch.plaintext.v2 ist dieselbe Bibliothek (Relocation, Karte 2750)
def deps = { m ->
    m.dependencies.findAll { it.scope != 'test' }.collect {
        [it.groupId.replace('ch.plaintext.v2', 'ch.plaintext'), it.artifactId, it.version ?: '-', it.type, it.classifier ?: '-', it.scope ?: 'compile', it.optional,
         it.exclusions.collect { x -> x.groupId + ':' + x.artifactId }.sort()].join(':')
    } as Set
}
def depAlt = deps(new MavenXpp3Reader().read(new ByteArrayInputStream(pom)))
def depNeu = deps(project.originalModel)
def anders = (alt.keySet() + neu.keySet()).findAll { alt[it] != neu[it] }.sort() +
        ((depAlt + depNeu) - depAlt.intersect(depNeu)).collect { "Abhängigkeit ${it}" }.sort()
if (anders) {
    def alle = (new String(hole('maven-metadata.xml') ?: new byte[0], 'UTF-8') =~ /<version>(\d+)\.(\d+)\.(\d+)<\/version>/).collect { [it[1] as int, it[2] as int, it[3] as int] }
    def max = alle.max { a, b -> a[0] <=> b[0] ?: a[1] <=> b[1] ?: a[2] <=> b[2] }
    throw new MojoFailureException("Vertrags-Regel (Karte 2908): Der Vertrag von ${project.artifactId} weicht von der veröffentlichten Version ${v} ab:\n  " +
            anders.join('\n  ') + "\n-> <version> im -api-POM und in den Modulen dieses Repos anheben (höchste veröffentlichte: ${max?.join('.')}), dann app und Abnehmer nachziehen")
}
log.info("Vertrags-Regel: ${project.artifactId} ${v} unverändert, ${neu.size()} Datei(en) gleich wie in Reposilite")
