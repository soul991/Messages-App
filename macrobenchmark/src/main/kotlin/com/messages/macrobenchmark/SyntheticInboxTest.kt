package com.messages.macrobenchmark

import org.junit.Test

/** Seed the isolated benchmark app for adb frame and memory measurements. */
class SyntheticInboxTest {
    @Test fun prepareInbox() {
        BenchmarkSeeder.seed(wipe = false)
    }
}
