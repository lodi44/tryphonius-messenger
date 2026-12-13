/*
 * Briar Desktop
 * Copyright (C) 2021-2025 The Briar Project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.briarproject.briar.desktop.threading

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.briarproject.bramble.api.db.DbCallable
import org.briarproject.bramble.api.db.Transaction
import org.briarproject.bramble.api.db.TransactionManager
import org.briarproject.bramble.api.lifecycle.LifecycleManager
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Guards against the regression that a failing database task leaves the calling
 * coroutine suspended forever (the continuation used to be resumed on the happy
 * path only). Every test runs under a timeout so a hang fails instead of blocking.
 */
@Suppress("HardCodedStringLiteral")
class BriarExecutorsImplTest {

    private val executors = mutableListOf<ExecutorService>()

    @AfterTest
    fun tearDown() {
        executors.forEach { it.shutdownNow() }
    }

    private fun singleThreadExecutor(): ExecutorService =
        Executors.newSingleThreadExecutor().also { executors.add(it) }

    private fun briarExecutors(
        lifecycleManager: LifecycleManager,
        db: TransactionManager,
    ): BriarExecutorsImpl {
        val executor = singleThreadExecutor()
        return BriarExecutorsImpl(
            uiExecutor = executor,
            dbExecutor = executor,
            ioExecutor = executor,
            lifecycleManager = lifecycleManager,
            db = db,
        )
    }

    private fun lifecycleManager() = stub<LifecycleManager> { _, _ -> null }

    private fun transactionManager(
        transaction: (task: DbCallable<*, *>) -> Any?,
    ) = stub<TransactionManager> { name, args ->
        when (name) {
            "transactionWithResult" -> {
                @Suppress("UNCHECKED_CAST")
                val task = args!![1] as DbCallable<*, *>
                transaction(task)
            }
            "startTransaction" -> Transaction(Any(), false)
            else -> null
        }
    }

    private fun transaction(): Transaction = Transaction(Any(), true)

    @Test
    fun runOnDbThreadReturnsResult() = runBlocking {
        val executors = briarExecutors(lifecycleManager(), transactionManager { null })
        val result = withTimeout(TIMEOUT) {
            executors.runOnDbThread { "result" }
        }
        assertEquals("result", result)
    }

    @Test
    fun runOnDbThreadResumesWithException() = runBlocking {
        val executors = briarExecutors(lifecycleManager(), transactionManager { null })
        val failure = withTimeout(TIMEOUT) {
            runCatching {
                executors.runOnDbThread<Unit> { throw IllegalStateException("db failure") }
            }
        }
        val exception = assertNotNull(failure.exceptionOrNull(), "coroutine was never resumed")
        assertEquals("db failure", exception.message)
    }

    @Test
    fun runOnDbThreadWithTransactionReturnsResult() = runBlocking {
        val txn = transaction()
        val executors = briarExecutors(
            lifecycleManager(),
            transactionManager { task -> task.call(txn) },
        )
        val result = withTimeout(TIMEOUT) {
            executors.runOnDbThreadWithTransaction(readOnly = true) { "result" }
        }
        assertEquals("result", result)
    }

    @Test
    fun runOnDbThreadWithTransactionResumesWithException() = runBlocking {
        val executors = briarExecutors(
            lifecycleManager(),
            transactionManager { throw IllegalStateException("transaction failure") },
        )
        val failure = withTimeout(TIMEOUT) {
            runCatching {
                executors.runOnDbThreadWithTransaction(readOnly = false) { "unreachable" }
            }
        }
        val exception = assertNotNull(failure.exceptionOrNull(), "coroutine was never resumed")
        assertEquals("transaction failure", exception.message)
    }

    @Test
    fun onDbThreadSurvivesFailingTask() {
        val executors = briarExecutors(lifecycleManager(), transactionManager { null })
        val executed = CountDownLatch(1)
        executors.onDbThread { throw IllegalStateException("db failure") }
        executors.onDbThread { executed.countDown() }
        assertTrue(executed.await(TIMEOUT, TimeUnit.MILLISECONDS), "database executor stopped working")
    }

    @Test
    fun onDbThreadWithTransactionSurvivesFailingTask() {
        val executors = briarExecutors(lifecycleManager(), transactionManager { null })
        val executed = CountDownLatch(1)
        executors.onDbThreadWithTransaction(readOnly = true) {
            throw IllegalStateException("transaction failure")
        }
        executors.onDbThread { executed.countDown() }
        assertTrue(executed.await(TIMEOUT, TimeUnit.MILLISECONDS), "database executor stopped working")
    }

    /**
     * Creates a stub implementation of [T] using reflection, so that the test does not
     * need a mocking library or hand-written implementations of the big bramble
     * interfaces.
     */
    private inline fun <reified T : Any> stub(
        noinline handler: (name: String, args: Array<out Any?>?) -> Any?,
    ): T {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "toString" -> "Stub<${T::class.java.simpleName}>"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                else -> handler(method.name, args)
            }
        } as T
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
