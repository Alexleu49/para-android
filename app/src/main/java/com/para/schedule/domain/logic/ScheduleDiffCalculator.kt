package com.para.schedule.domain.logic

import com.para.schedule.domain.model.LessonChange
import com.para.schedule.domain.model.LessonItem
import com.para.schedule.domain.model.ScheduleDiff

object ScheduleDiffCalculator {

    private data class SlotKey(
        val date: java.time.LocalDate,
        val pairNumber: Int
    )

    fun compare(
        existingWeekId: Long,
        existingLessons: List<LessonItem>,
        incomingLessons: List<LessonItem>
    ): ScheduleDiff {
        val oldMap = existingLessons.associateBy { SlotKey(it.date, it.pairNumber) }
        val newMap = incomingLessons.associateBy { SlotKey(it.date, it.pairNumber) }

        val added = mutableListOf<LessonItem>()
        val removed = mutableListOf<LessonItem>()
        val subjectChanged = mutableListOf<LessonChange>()
        val timeChanged = mutableListOf<LessonChange>()

        for ((key, newLesson) in newMap) {
            val oldLesson = oldMap[key]
            if (oldLesson == null) {
                added.add(newLesson)
            } else {
                val subjDiff = !oldLesson.originalSubject.equals(newLesson.originalSubject, ignoreCase = true)
                val timeDiff = oldLesson.startTime != newLesson.startTime || oldLesson.endTime != newLesson.endTime
                if (subjDiff) {
                    subjectChanged.add(LessonChange(oldLesson, newLesson))
                }
                if (timeDiff) {
                    timeChanged.add(LessonChange(oldLesson, newLesson))
                }
            }
        }

        for ((key, oldLesson) in oldMap) {
            if (!newMap.containsKey(key)) {
                removed.add(oldLesson)
            }
        }

        return ScheduleDiff(
            existingWeekId = existingWeekId,
            added = added.sortedWith(compareBy({ it.date }, { it.pairNumber })),
            removed = removed.sortedWith(compareBy({ it.date }, { it.pairNumber })),
            subjectChanged = subjectChanged.sortedWith(compareBy({ it.newLesson.date }, { it.newLesson.pairNumber })),
            timeChanged = timeChanged.sortedWith(compareBy({ it.newLesson.date }, { it.newLesson.pairNumber }))
        )
    }
}
