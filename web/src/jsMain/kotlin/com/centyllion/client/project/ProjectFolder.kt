package com.centyllion.client.project

import kotlin.js.Promise

/**
 * Dossier de projet NetBioDyn / PAUL manipulé par le navigateur (File System Access API).
 *
 * Un projet est un dossier contenant `<Nom>.nbd2`, son descripteur `<Nom>.paul` (XML, même format
 * que PAUL/NISMA), un éventuel `<Nom>.ni` et les sous-dossiers `captures/` et `exports/`. Le dossier
 * choisi devient aussi le dossier de travail des captures et des exports.
 */
object ProjectFolder {

    private val access: dynamic = js("""(function () {
        function supported() { return typeof window.showDirectoryPicker === 'function'; }
        function pick() { return window.showDirectoryPicker({ mode: 'readwrite' }); }
        function readText(dir, name) {
            return dir.getFileHandle(name).then(function (h) { return h.getFile(); }).then(function (f) { return f.text(); });
        }
        function writeText(dir, name, content) {
            return dir.getFileHandle(name, { create: true })
                .then(function (h) { return h.createWritable(); })
                .then(function (w) { return w.write(content).then(function () { return w.close(); }); });
        }
        function exists(dir, name) {
            return dir.getFileHandle(name).then(function () { return true; }, function () { return false; });
        }
        function ensureDir(dir, name) {
            return dir.getDirectoryHandle(name, { create: true }).then(function () { return true; });
        }
        function listFiles(dir) {
            var it = dir.entries();
            var files = [];
            function loop() {
                return it.next().then(function (step) {
                    if (step.done) return files;
                    if (step.value[1] && step.value[1].kind === 'file') files.push(step.value[0]);
                    return loop();
                });
            }
            return loop();
        }
        function escapeXml(value) {
            return String(value || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;').replace(/'/g, '&apos;');
        }
        function descriptorXml(stem, title, description, modelFile, scriptFile) {
            var lines = ['<?xml version="1.0" encoding="utf-8"?>',
                '<project id="' + escapeXml(stem) + '" title="' + escapeXml(title || stem) + '" script="' + escapeXml(scriptFile || '') + '">',
                '  <description>' + escapeXml(description || '') + '</description>',
                '  <files>',
                '    <file name="' + escapeXml(modelFile) + '" kind="model"/>'];
            if (scriptFile) lines.push('    <file name="' + escapeXml(scriptFile) + '" kind="script"/>');
            lines.push('  </files>', '</project>', '');
            return lines.join('\n');
        }
        function prepareProject(dir, stem, title, description, modelFile) {
            return ensureDir(dir, 'captures').then(function () {
                return ensureDir(dir, 'exports');
            }).then(function () {
                return listFiles(dir);
            }).then(function (files) {
                var candidate = stem + '.ni';
                var scripts = files.filter(function (f) { return f.slice(-3) === '.ni'; }).sort();
                var scriptFile = files.indexOf(candidate) >= 0 ? candidate : (scripts.length ? scripts[0] : null);
                return exists(dir, stem + '.paul').then(function (present) {
                    if (present) return false;
                    var xml = descriptorXml(stem, title, description, modelFile, scriptFile);
                    return writeText(dir, stem + '.paul', xml).then(function () { return true; });
                });
            });
        }
        return {
            supported: supported, pick: pick, readText: readText, writeText: writeText,
            exists: exists, ensureDir: ensureDir, listFiles: listFiles, prepareProject: prepareProject
        };
    })()""")

    fun isSupported(): Boolean = try { access.supported() as Boolean } catch (_: Throwable) { false }

    fun pick(): Promise<dynamic> = access.pick() as Promise<dynamic>

    fun readText(directory: dynamic, name: String): Promise<dynamic> =
        access.readText(directory, name) as Promise<dynamic>

    fun writeText(directory: dynamic, name: String, content: String): Promise<dynamic> =
        access.writeText(directory, name, content) as Promise<dynamic>

    fun exists(directory: dynamic, name: String): Promise<dynamic> =
        access.exists(directory, name) as Promise<dynamic>

    fun listFiles(directory: dynamic): Promise<dynamic> =
        access.listFiles(directory) as Promise<dynamic>

    /** Nom de projet lisible et sûr pour un nom de fichier (sans extension). */
    fun stemOf(raw: String?): String {
        val base = (raw ?: "").trim().substringAfterLast('/').substringAfterLast('\\')
            .removeSuffix(".nbd2").removeSuffix(".netbiodyn").removeSuffix(".paul")
        val cleaned = base.map { c ->
            if (c.isLetterOrDigit() || c == '_' || c == '-' || c == '.') c else '_'
        }.joinToString("").trim('.', '_', '-').take(64)
        return cleaned.ifBlank { "model" }
    }

    /** Crée `captures/`, `exports/` et, s'il manque, le descripteur `<stem>.paul`. */
    fun prepareProject(
        directory: dynamic, stem: String, title: String, description: String,
        modelFile: String, onDone: (Boolean) -> Unit
    ) {
        try {
            val promise = access.prepareProject(directory, stem, title, description, modelFile) as Promise<dynamic>
            promise.then { created: dynamic -> onDone(created as? Boolean ?: false) }
                .catch { _: dynamic -> onDone(false) }
        } catch (_: Throwable) {
            onDone(false)
        }
    }
}
