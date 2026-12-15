package com.yoga.bookkeeping.ui

import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryPickerTest {
    private val food = Category(1, "餐饮", null, CategoryKind.EXPENSE, true, 10)
    private val breakfast = Category(2, "早餐", 1, CategoryKind.EXPENSE, true, 10)
    private val lunch = Category(3, "午餐", 1, CategoryKind.EXPENSE, true, 20)
    private val other = Category(4, "其他", null, CategoryKind.EXPENSE, true, 20)
    private val salary = Category(5, "工资", null, CategoryKind.INCOME, true, 10)

    @Test
    fun directoriesSeparateContainersFromDirectLeaves() {
        val directories = categoryDirectories(
            listOf(food, lunch, breakfast, other, salary),
            CategoryKind.EXPENSE,
        )

        assertEquals(listOf("餐饮", "其他"), directories.map { it.root.name })
        assertEquals(listOf("早餐", "午餐"), directories.first().children.map { it.name })
        assertEquals(listOf(2L, 3L, 4L), selectableCategoryIds(
            listOf(food, lunch, breakfast, other, salary),
            CategoryKind.EXPENSE,
        ).sorted())
    }

    @Test
    fun disabledParentOrAllChildrenHideADirectory() {
        val categories = listOf(
            food.copy(active = false),
            breakfast.copy(active = false),
            other,
        )
        assertEquals(listOf("其他"), categoryDirectories(categories, CategoryKind.EXPENSE).map { it.root.name })

        val activeParentWithoutActiveChildren = listOf(food, breakfast.copy(active = false), other)
        assertEquals(
            listOf("其他"),
            categoryDirectories(activeParentWithoutActiveChildren, CategoryKind.EXPENSE).map { it.root.name },
        )
    }

    @Test
    fun recentCategoriesAreConfirmedSelectableAndLimitedPerKind() {
        val categories = listOf(food, breakfast, lunch, salary)
        val views = listOf(
            entry(1, lunch.id, confirmedAt = 300),
            entry(2, breakfast.id, confirmedAt = 200),
            entry(3, lunch.id, confirmedAt = 100),
            entry(4, salary.id, confirmedAt = 400),
            entry(5, breakfast.id, status = EntryStatus.PENDING, confirmedAt = 500),
        )

        assertEquals(
            listOf(lunch.id, breakfast.id),
            recentCategoryIds(views, categories, CategoryKind.EXPENSE, limit = 4),
        )
        assertEquals(listOf(salary.id), recentCategoryIds(views, categories, CategoryKind.INCOME))
    }

    @Test
    fun pathUsesCurrentCategoryNameWhileStatsKeepTheRoot() {
        assertEquals("餐饮 · 午餐", categoryPath(lunch.id, listOf(food, lunch)))
        assertEquals("工资", categoryPath(salary.id, listOf(salary)))
        assertEquals(null, categoryPath(null, listOf(salary)))
    }

    private fun entry(
        id: Long,
        categoryId: Long,
        status: EntryStatus = EntryStatus.CONFIRMED,
        confirmedAt: Long? = 100,
    ) = EntryView(
        entry = LedgerEntry(
            id = id,
            type = EntryType.EXPENSE,
            status = status,
            amountCents = 100,
            occurredAt = 1,
            channelId = 1,
            categoryId = categoryId,
            source = EntrySource.MANUAL,
            confirmedAt = confirmedAt,
        ),
        channelName = "现金",
        targetChannelName = null,
        categoryName = "分类",
        parentCategoryName = null,
        topCategoryId = categoryId,
    )
}
