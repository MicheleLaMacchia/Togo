package it.togo.app.domain.model

sealed interface TaxonomyLevel {
    val id: Long
    val name: String
    val sortOrder: Int

    data class Level1(
        override val id: Long,
        override val name: String,
        override val sortOrder: Int
    ) : TaxonomyLevel

    data class Level2(
        override val id: Long,
        override val name: String,
        override val sortOrder: Int,
        val level1Id: Long
    ) : TaxonomyLevel

    data class Level3(
        override val id: Long,
        override val name: String,
        override val sortOrder: Int,
        val level2Id: Long,
        val isUserDefined: Boolean = false
    ) : TaxonomyLevel
}

/** Esito della rinomina di una categoria di Livello 3 definita dall'utente. */
sealed interface RenameUserLevel3Result {
    data class Renamed(val level3: TaxonomyLevel.Level3) : RenameUserLevel3Result

    /** Esiste già una categoria con lo stesso nome nello stesso Livello 2. */
    data class Duplicate(val existing: TaxonomyLevel.Level3) : RenameUserLevel3Result

    /** Nome vuoto/non valido o categoria non modificabile dall'utente. */
    data object Invalid : RenameUserLevel3Result
}

/** Esito dell'eliminazione di una categoria di Livello 3 definita dall'utente. */
sealed interface DeleteUserLevel3Result {
    data object Deleted : DeleteUserLevel3Result

    /** La categoria contiene ancora prodotti e non può essere eliminata senza pulizia/spostamento. */
    data class InUse(val productCount: Int) : DeleteUserLevel3Result

    /** Categoria inesistente o predefinita dal catalogo. */
    data object NotDeletable : DeleteUserLevel3Result
}