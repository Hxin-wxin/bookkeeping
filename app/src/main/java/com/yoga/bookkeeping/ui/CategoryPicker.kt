package com.yoga.bookkeeping.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.ui.theme.Motion

internal data class CategoryDirectory(
    val root: Category,
    val children: List<Category>,
    val selectDirectly: Boolean,
)

internal fun categoryKindFor(type: EntryType): CategoryKind =
    if (type == EntryType.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE

/**
 * A root with defined children is a directory even while all of its children are disabled.
 * A root with no defined children is itself a selectable leaf.
 */
internal fun categoryDirectories(categories: List<Category>, kind: CategoryKind): List<CategoryDirectory> {
    val ofKind = categories.filter { it.kind == kind }
    val roots = ofKind.filter { it.parentId == null }
        .sortedWith(compareBy<Category> { it.sortOrder }.thenBy { it.id })
    return roots.mapNotNull { root ->
        if (!root.active) return@mapNotNull null
        val definedChildren = ofKind.filter { it.parentId == root.id }
        if (definedChildren.isEmpty()) {
            CategoryDirectory(root = root, children = emptyList(), selectDirectly = true)
        } else {
            val activeChildren = definedChildren.filter { it.active }
                .sortedWith(compareBy<Category> { it.sortOrder }.thenBy { it.id })
            if (activeChildren.isEmpty()) null
            else CategoryDirectory(root = root, children = activeChildren, selectDirectly = false)
        }
    }
}

internal fun selectableCategoryIds(categories: List<Category>, kind: CategoryKind): Set<Long> =
    categoryDirectories(categories, kind).flatMap { directory ->
        if (directory.selectDirectly) listOf(directory.root.id)
        else directory.children.map { it.id }
    }.toSet()

internal fun recentCategoryIds(
    entries: List<EntryView>,
    categories: List<Category>,
    kind: CategoryKind,
    limit: Int = 4,
): List<Long> {
    val selectable = selectableCategoryIds(categories, kind)
    return entries.asSequence()
        .filter { it.entry.status == EntryStatus.CONFIRMED }
        .filter { it.entry.categoryId in selectable }
        .sortedByDescending { it.entry.confirmedAt ?: it.entry.updatedAt }
        .mapNotNull { it.entry.categoryId }
        .distinct()
        .take(limit)
        .toList()
}

internal fun categoryPath(
    categoryId: Long?,
    categories: List<Category>,
    separator: String = " · ",
): String? {
    val category = categories.firstOrNull { it.id == categoryId } ?: return null
    val parent = categories.firstOrNull { it.id == category.parentId }
    return if (parent == null) category.name else "${parent.name}$separator${category.name}"
}

@Composable
fun CategoryPickerField(
    label: String,
    selectedId: Long?,
    kind: CategoryKind,
    categories: List<Category>,
    recentIds: List<Long>,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedText = categoryPath(selectedId, categories)
        ?: if (selectedId == null) "请选择" else "分类不可用"
    Column(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                selectedText,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
    }
    if (expanded) {
        CategoryPickerPanel(
            kind = kind,
            selectedId = selectedId,
            categories = categories,
            recentIds = recentIds,
            onSelect = {
                expanded = false
                onSelect(it)
            },
            onDismiss = { expanded = false },
        )
    }
}

@Composable
private fun CategoryPickerPanel(
    kind: CategoryKind,
    selectedId: Long?,
    categories: List<Category>,
    recentIds: List<Long>,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var openRootId by remember { mutableStateOf<Long?>(null) }
    val directories = remember(categories, kind) { categoryDirectories(categories, kind) }
    val openDirectory = directories.firstOrNull { it.root.id == openRootId && !it.selectDirectly }
    val selectableIds = remember(directories) {
        directories.flatMap { directory ->
            if (directory.selectDirectly) listOf(directory.root.id)
            else directory.children.map { it.id }
        }.toSet()
    }
    val recent = recentIds.filter { it in selectableIds }.distinct().take(4)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Surface(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.82f),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                tonalElevation = 6.dp,
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (openDirectory != null) {
                            TextButton(onClick = { openRootId = null }) { Text("‹ 返回") }
                        }
                        Text(
                            openDirectory?.root?.name ?: if (kind == CategoryKind.EXPENSE) "选择支出分类" else "选择收入分类",
                            modifier = Modifier.weight(1f).padding(start = if (openDirectory == null) 4.dp else 0.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton(onClick = onDismiss) { Text("关闭") }
                    }
                    AnimatedContent(
                        targetState = openRootId,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        transitionSpec = {
                            if (targetState != null) {
                                (
                                    slideInHorizontally(tween(Motion.Medium)) { it / 5 } +
                                        fadeIn(tween(Motion.Medium))
                                    ).togetherWith(
                                    slideOutHorizontally(tween(Motion.Short)) { -it / 5 } +
                                        fadeOut(tween(Motion.Instant)),
                                )
                            } else {
                                (
                                    slideInHorizontally(tween(Motion.Medium)) { -it / 5 } +
                                        fadeIn(tween(Motion.Medium))
                                    ).togetherWith(
                                    slideOutHorizontally(tween(Motion.Short)) { it / 5 } +
                                        fadeOut(tween(Motion.Instant)),
                                )
                            }
                        },
                        label = "categoryLevel",
                    ) { rootId ->
                        val directory = directories.firstOrNull { it.root.id == rootId && !it.selectDirectly }
                        if (directory != null) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(directory.children, key = { it.id }) { child ->
                                    CategoryChoiceButton(
                                        text = child.name,
                                        selected = child.id == selectedId,
                                        onClick = { onSelect(child.id) },
                                    )
                                }
                            }
                        } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (recent.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    PickerSectionTitle("最近使用")
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        recent.forEach { id ->
                                            val name = categoryPath(id, categories) ?: return@forEach
                                            FilledTonalButton(onClick = { onSelect(id) }) {
                                                Text(name)
                                            }
                                        }
                                    }
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                PickerSectionTitle(if (kind == CategoryKind.EXPENSE) "全部目录" else "全部收入分类")
                            }
                            if (directories.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        "暂时没有可用分类",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 24.dp),
                                    )
                                }
                            } else {
                                items(directories, key = { it.root.id }) { directory ->
                                    if (directory.selectDirectly) {
                                        CategoryChoiceButton(
                                            text = directory.root.name,
                                            selected = directory.root.id == selectedId,
                                            onClick = { onSelect(directory.root.id) },
                                        )
                                    } else {
                                        FilledTonalButton(
                                            onClick = { openRootId = directory.root.id },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                        ) {
                                            Text(
                                                directory.root.name,
                                                modifier = Modifier.weight(1f),
                                                textAlign = TextAlign.Start,
                                            )
                                            Text("›")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun PickerSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun CategoryChoiceButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val content: @Composable () -> Unit = {
        Text(
            if (selected) "$text  ✓" else text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            content = { content() },
        )
    } else {
        FilledTonalButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            content = { content() },
        )
    }
}
