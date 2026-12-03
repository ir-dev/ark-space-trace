package ark.spacetrace.learning

import java.io.File
import kotlin.system.exitProcess

/**
 * Command-line content check, the same rules as the :learning tests:
 *     ./gradlew :learning:checkContent        (or java -cp ... ark.spacetrace.learning.CheckContentKt content)
 * Prints every issue and exits 1 if there is any.
 */
fun main(args: Array<String>) {
    val dir = File(args.firstOrNull() ?: "content")
    val bundle = try {
        ContentBundle.loadDirectory(dir)
    } catch (e: Exception) {
        System.err.println("LOAD ERROR: ${e.message}")
        exitProcess(2)
    }
    val issues = ContentValidator.validate(bundle).map { it.toString() } +
        Misconceptions.forbiddenProblems(bundle).map { "MISCONCEPTION $it" } +
        Misconceptions.requiredProblems(bundle).map { "REQUIRED $it" }
    println("${bundle.lessons.size} lessons, ${bundle.glossary.size} glossary terms, ${bundle.sources.size} sources")
    issues.forEach(::println)
    println(if (issues.isEmpty()) "OK: no issues" else "${issues.size} issue(s)")
    exitProcess(if (issues.isEmpty()) 0 else 1)
}
