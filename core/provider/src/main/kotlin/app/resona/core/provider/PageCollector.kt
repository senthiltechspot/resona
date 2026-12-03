package app.resona.core.provider

import kotlinx.coroutines.CancellationException

suspend fun <T> collectProviderPages(
    pageSize: Int = 100,
    load: suspend (PageRequest) -> ProviderResult<ProviderPage<T>>,
): ProviderResult<List<T>> {
    val items = mutableListOf<T>()
    val visited = mutableSetOf<PageCursor>()
    var cursor: PageCursor? = null

    return try {
        do {
            val result = load(PageRequest(cursor, pageSize))
            val page = when (result) {
                is ProviderResult.Failure -> return result
                is ProviderResult.Success -> result.value
            }
            items += page.items
            cursor = page.nextCursor
            if (cursor != null && !visited.add(cursor)) {
                return ProviderResult.Failure(ProviderFailure.MalformedData("nextCursor"))
            }
        } while (cursor != null)
        ProviderResult.Success(items)
    } catch (cancelled: CancellationException) {
        throw cancelled
    }
}
