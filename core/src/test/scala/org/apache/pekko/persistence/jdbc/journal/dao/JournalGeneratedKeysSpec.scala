/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.pekko.persistence.jdbc.journal.dao

import java.lang.reflect.{ InvocationTargetException, Proxy }
import java.sql.{ Connection, DriverManager, Statement }
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration._
import scala.concurrent.{ Await, ExecutionContext }
import scala.util.Using

import slick.jdbc.H2Profile.api._
import slick.jdbc.{ H2Profile, JdbcDataSource }

import org.apache.pekko.persistence.jdbc.config.{ EventJournalTableConfiguration, EventTagTableConfiguration }
import org.apache.pekko.persistence.jdbc.journal.dao.JournalTables.JournalPekkoSerializationRow

import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

import com.typesafe.config.ConfigFactory

class JournalGeneratedKeysSpec extends AnyWordSpec with Matchers {
  private implicit val ec: ExecutionContext = ExecutionContext.parasitic

  private def row(sequenceNr: Long): JournalPekkoSerializationRow =
    JournalPekkoSerializationRow(0L, false, "pid", sequenceNr, "writer", 0L, "", Array[Byte](1), 1, "", None, None,
      None)

  // Observe requests for generated keys and tag-table statements at the JDBC boundary; all SQL still runs against a
  // real H2 connection.
  private final class CountingSource extends JdbcDataSource {
    private val requests = new AtomicInteger
    private val tagStatementCount = new AtomicInteger
    def keyRequests: Int = requests.get()
    def tagStatements: Int = tagStatementCount.get()

    override val maxConnections: Option[Int] = None
    override def close(): Unit = ()
    override def createConnection(): Connection = {
      val raw =
        DriverManager.getConnection("jdbc:h2:mem:;INIT=RUNSCRIPT FROM 'classpath:schema/h2/h2-create-schema.sql'")
      val api = classOf[Connection]
      api.cast(Proxy.newProxyInstance(api.getClassLoader, Array(api),
        (_, method, args) => {
          if (method.getName == "prepareStatement" && args(0).toString.contains("event_tag")) {
            val _ = tagStatementCount.incrementAndGet()
          }
          if (method.getName == "prepareStatement" && args.length == 2) {
            val requestsKeys = args(1) match {
              case names: Array[String]    => names.nonEmpty
              case indexes: Array[Int]     => indexes.nonEmpty
              case mode: java.lang.Integer => mode.intValue() == Statement.RETURN_GENERATED_KEYS
              case _                       => false
            }
            if (requestsKeys) { val _ = requests.incrementAndGet() }
          }
          try method.invoke(raw, Option(args).getOrElse(Array.empty[AnyRef]): _*)
          catch { case e: InvocationTargetException => throw e.getCause }
        }))
    }
  }

  for (legacyTagKey <- List(true, false)) {
    s"Journal writes with legacy-tag-key=$legacyTagKey" should {
      "skip generated keys and tag statements for untagged batches and keep mixed-batch tags on the correct event" in {
        val defaults = ConfigFactory.load().getConfig("jdbc-journal")
        val config = if (legacyTagKey) defaults
        else ConfigFactory.parseString("tables.event_tag.legacy-tag-key = false").withFallback(defaults)
        val queries = new JournalQueries(H2Profile,
          new EventJournalTableConfiguration(config), new EventTagTableConfiguration(config))
        val source = new CountingSource
        Using.resource(Database.forSource(source)) { db =>
          val writes = for {
            emptyResult <- queries.writeJournalRows(Seq.empty)
            untaggedResult <- queries.writeJournalRows(Seq(row(12) -> Set.empty[String], row(11) -> Set.empty[String]))
            afterUntagged = source.keyRequests
            tagStatementsAfterUntagged = source.tagStatements
            mixedResult <-
              queries.writeJournalRows(Seq(row(14) -> Set("blue"), row(13) -> Set.empty[String], row(15) -> Set("red")))
            afterMixed = source.keyRequests
            tagStatementsAfterMixed = source.tagStatements
            events <- sql"""select "sequence_number", "ordering" from "event_journal" order by 1""".as[
              (Long, Long)]
            tags <- sql"""select "sequence_number", "tag", "event_id" from "event_tag" order by 1""".as[
              (Long, String, Option[Long])]
          } yield ((emptyResult, untaggedResult, mixedResult), afterUntagged, afterMixed,
            (tagStatementsAfterUntagged, tagStatementsAfterMixed), events, tags)

          val (results, afterUntagged, afterMixed, tagStatements, events, tags) =
            Await.result(db.run(writes.transactionally), 10.seconds)
          // An untagged batch has nothing to write to the tag table; only the mixed batch may touch it.
          tagStatements shouldBe ((0, 1))
          if (legacyTagKey) results shouldBe ((Some(0), Some(0), Some(2)))
          else results shouldBe (((), (), Some(2)))
          afterUntagged shouldBe 0
          (afterMixed > afterUntagged) shouldBe legacyTagKey
          events.map(_._1) shouldBe (11L to 15L)
          val ids = events.toMap
          tags shouldBe Seq(
            (14L, "blue", Option.when(legacyTagKey)(ids(14L))),
            (15L, "red", Option.when(legacyTagKey)(ids(15L))))
        }
      }
    }
  }
}
