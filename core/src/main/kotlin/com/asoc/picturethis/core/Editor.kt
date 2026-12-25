package com.asoc.picturethis.core

import java.util.UUID

/** One change to a scene. [base] is the revision the change was made against. */
data class Edit(
    val base: Int,
    val scene: Scene,
    val label: String,
    val id: String = UUID.randomUUID().toString(),
)

/**
 * Immutable history. Each committed change is one step, so a whole drag is one undo.
 * [past] and [future] hold earlier and undone scenes, oldest first and nearest first.
 */
data class History(
    val scene: Scene = Scene(),
    val revision: Int = 0,
    val past: List<Scene> = emptyList(),
    val future: List<Scene> = emptyList(),
    val lastEdit: String? = null,
) {
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    /**
     * Applies [edit]. A repeated id is ignored. An edit made against an older revision is refused by returning
     * the same history, so a late result can never replace newer work.
     */
    fun commit(edit: Edit): History {
        if (edit.id == lastEdit || edit.base != revision) return this
        val next = edit.scene.sane()
        if (next == scene) return this
        return History(next, revision + 1, (past + scene).takeLast(LIMIT), emptyList(), edit.id)
    }

    fun undo(): History =
        if (past.isEmpty()) this
        else History(past.last(), revision + 1, past.dropLast(1), listOf(scene) + future, null)

    fun redo(): History =
        if (future.isEmpty()) this
        else History(future.first(), revision + 1, past + scene, future.drop(1), null)

    /** Masks any step still needs. Everything else can be cleaned up. */
    fun masks(): Set<String> = (past + scene + future).flatMap { listOfNotNull(it.subjectMask, it.protectMask) }.toSet()

    companion object { const val LIMIT = 60 }
}
