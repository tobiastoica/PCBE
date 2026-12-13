package com.example.micromobility.testutil

import com.example.micromobility.domain.common.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler

@OptIn(ExperimentalCoroutinesApi::class)
class TestSchedulerClock(
    private val scheduler: TestCoroutineScheduler,
    private val initialEpochMillis: Long = 1_700_000_000_000L
) : Clock {
    override fun nowEpochMillis(): Long = initialEpochMillis + scheduler.currentTime
}