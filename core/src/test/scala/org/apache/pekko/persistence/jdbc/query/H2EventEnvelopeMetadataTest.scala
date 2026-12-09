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

package org.apache.pekko.persistence.jdbc.query

import org.apache.pekko
import pekko.persistence.jdbc.query.scaladsl.JdbcReadJournal
import pekko.persistence.journal.Tagged
import pekko.persistence.query.{ NoOffset, PersistenceQuery }
import pekko.persistence.{ AtomicWrite, PersistentRepr }
import pekko.stream.scaladsl.Sink
import pekko.stream.{ Materializer, SystemMaterializer }

final class H2EventEnvelopeMetadataTest extends QueryTestSpec("h2-application.conf") with H2Cleaner {

  it should "preserve optional event metadata in queries by persistence ID and by tag" in
  withActorSystem { implicit system =>
    import system.dispatcher
    implicit val mat: Materializer = SystemMaterializer(system).materializer

    val pid = "order-1"
    val tag = "orders"
    val created = PersistentRepr(Tagged("created", Set(tag)), 1L, pid).withMetadata("trace-123")
    val shipped = PersistentRepr(Tagged("shipped", Set(tag)), 2L, pid)
    withDao { dao =>
      dao.asyncWriteMessages(Seq(AtomicWrite(Seq(created, shipped)))).futureValue.foreach(_.get)
    }

    val journal = PersistenceQuery(system).readJournalFor[JdbcReadJournal](JdbcReadJournal.Identifier)
    val byId = journal.currentEventsByPersistenceId(pid, 1L, Long.MaxValue).runWith(Sink.seq).futureValue
    val byTag = journal.currentEventsByTag(tag, NoOffset).runWith(Sink.seq).futureValue

    Seq("by persistence ID" -> byId, "by tag" -> byTag).foreach { case (query, envelopes) =>
      withClue(s"$query: ") {
        envelopes.map(e => (e.persistenceId, e.sequenceNr, e.event, e.eventMetadata)) shouldBe Seq(
          (pid, 1L, "created", Some("trace-123")),
          (pid, 2L, "shipped", None))
      }
    }
  }
}
