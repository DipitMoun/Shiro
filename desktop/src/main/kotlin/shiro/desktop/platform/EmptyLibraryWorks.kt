package shiro.desktop.platform

import eu.kanade.tachiyomi.data.social.platform.LibraryWork
import eu.kanade.tachiyomi.data.social.platform.LibraryWorks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** The desktop app has no library yet (step 3): nothing to share in the library room. */
object EmptyLibraryWorks : LibraryWorks {
    override fun anime(): Flow<List<LibraryWork>> = flowOf(emptyList())
    override fun manga(): Flow<List<LibraryWork>> = flowOf(emptyList())
}
