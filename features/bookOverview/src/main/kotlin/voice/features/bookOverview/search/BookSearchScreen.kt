package voice.features.bookOverview.search

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SentimentDissatisfied
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import voice.core.data.BookId
import voice.features.bookOverview.overview.BookOverviewLayoutMode
import voice.features.bookOverview.views.LibraryGridBook
import voice.features.bookOverview.views.ListBookRow
import voice.features.bookOverview.views.booksColumnCount
import voice.core.strings.R as StringsR

@Composable
internal fun BookSearchContent(
  sharedTransitionScope: SharedTransitionScope?,
  viewState: BookSearchViewState,
  contentPadding: PaddingValues,
  onQueryChange: (String) -> Unit,
  onBookClick: (BookId) -> Unit,
  onBookLongClick: (BookId) -> Unit,
) {
  when (viewState) {
    is BookSearchViewState.EmptySearch -> {
      val hasSuggestions = viewState.recentQueries.isNotEmpty() || viewState.suggestedAuthors.isNotEmpty()
      if (!hasSuggestions) {
        BookSearchEmptyPrompt(contentPadding = contentPadding)
        return
      }
      LazyColumn(contentPadding = contentPadding) {
        item {
          Spacer(modifier = Modifier.size(16.dp))
        }
        items(viewState.recentQueries) { query ->
          ListItem(
            modifier = Modifier.clickable { onQueryChange(query) },
            headlineContent = { Text(query) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
              Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = stringResource(id = StringsR.string.cover_search_icon_recent),
              )
            },
          )
        }
        items(viewState.suggestedAuthors) { author ->
          ListItem(
            modifier = Modifier.clickable { onQueryChange(author) },
            headlineContent = { Text(author) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
              Icon(
                imageVector = Icons.Outlined.SentimentSatisfied,
                contentDescription = stringResource(id = StringsR.string.cover_search_author),
              )
            },
          )
        }
      }
    }
    is BookSearchViewState.SearchResults -> {
      when {
        viewState.isLoading -> {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(contentPadding)
              .testTag("book-search-loading"),
            contentAlignment = Alignment.Center,
          ) {
            CircularProgressIndicator()
          }
        }
        viewState.books.isEmpty() -> {
          BookSearchNoResults(
            query = viewState.query,
            contentPadding = contentPadding,
            onClearQuery = { onQueryChange("") },
          )
        }
        else -> {
          when (viewState.layoutMode) {
            BookOverviewLayoutMode.List -> {
              LazyColumn(
                contentPadding = PaddingValues(vertical = 16.dp),
                modifier = Modifier
                  .testTag("book-search-results")
                  .padding(contentPadding)
                  .padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = {
                  items(viewState.books) { book ->
                    ListBookRow(
                      book = book,
                      onBookClick = onBookClick,
                      onBookLongClick = onBookLongClick,
                      sharedTransitionScope = sharedTransitionScope,
                    )
                  }
                },
              )
            }
            BookOverviewLayoutMode.Grid, BookOverviewLayoutMode.Books -> {
              val booksMode = viewState.layoutMode == BookOverviewLayoutMode.Books
              BoxWithConstraints(Modifier.padding(contentPadding)) {
                val columns = if (booksMode) {
                  booksColumnCount(maxWidth, viewState.booksPerRow, LocalDensity.current.fontScale)
                } else {
                  (maxWidth / 180.dp).toInt().coerceAtLeast(1)
                }
                LazyVerticalGrid(
                  modifier = Modifier.testTag("book-search-results"),
                  columns = GridCells.Fixed(columns),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  contentPadding = PaddingValues(horizontal = if (booksMode) 12.dp else 8.dp, vertical = 8.dp),
                  content = {
                    items(viewState.books, key = { it.id.value }) { book ->
                      LibraryGridBook(
                        booksMode = booksMode,
                        book = book,
                        onBookClick = onBookClick,
                        onBookLongClick = onBookLongClick,
                        sharedTransitionScope = sharedTransitionScope,
                        compact = booksMode && columns >= 3 && maxWidth / columns < 144.dp,
                      )
                    }
                  },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BookSearchEmptyPrompt(contentPadding: PaddingValues) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(contentPadding)
      .padding(horizontal = 32.dp)
      .testTag("book-search-empty"),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      imageVector = Icons.Outlined.Search,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(48.dp),
    )
    Spacer(modifier = Modifier.size(16.dp))
    Text(
      text = stringResource(id = StringsR.string.search_empty_title),
      style = MaterialTheme.typography.titleMedium,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.size(8.dp))
    Text(
      text = stringResource(id = StringsR.string.search_empty_hint),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
  }
}

@Composable
private fun BookSearchNoResults(
  query: String,
  contentPadding: PaddingValues,
  onClearQuery: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(contentPadding)
      .padding(horizontal = 32.dp)
      .testTag("book-search-no-results"),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      imageVector = Icons.Outlined.SentimentDissatisfied,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(48.dp),
    )
    Spacer(modifier = Modifier.size(16.dp))
    Text(
      text = stringResource(id = StringsR.string.search_no_results_title, query),
      style = MaterialTheme.typography.titleMedium,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.size(8.dp))
    Text(
      text = stringResource(id = StringsR.string.search_no_results_hint),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.size(16.dp))
    Button(onClick = onClearQuery) {
      Text(text = stringResource(id = StringsR.string.search_clear))
    }
  }
}
