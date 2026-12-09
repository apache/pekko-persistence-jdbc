/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * license agreements; and to You under the Apache License, version 2.0:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * This file is part of the Apache Pekko project, which was derived from Akka.
 */

/*
 * Copyright (C) 2014 - 2019 Dennis Vriend <https://github.com/dnvriend>
 * Copyright (C) 2019 - 2021 Lightbend Inc. <https://www.lightbend.com>
 */

package org.apache.pekko.persistence.jdbc.query

import scala.concurrent.duration._

import org.apache.pekko
import pekko.pattern.ask
import pekko.persistence.jdbc.query.JournalSequenceActor.{ GetMaxOrderingId, MaxOrderingId }
import pekko.persistence.jdbc.query.scaladsl.JdbcReadJournal
import pekko.persistence.journal.{ EventSeq, ReadEventAdapter, Tagged, WriteEventAdapter }
import pekko.persistence.query.{ EventEnvelope, NoOffset, PersistenceQuery, Sequence }
import pekko.stream.scaladsl.Sink

import com.typesafe.config.ConfigValueFactory

object EventAdapterTest {
  case class Event(value: String) {
    def adapted = EventAdapted(value)
  }

  case class TaggedEvent(event: Event, tag: String)

  case class TaggedAsyncEvent(event: Event, tag: String)

  case class EventAdapted(value: String) {
    def restored = EventRestored(value)
  }

  case class EventRestored(value: String)

  class TestReadEventAdapter extends ReadEventAdapter {
    override def fromJournal(event: Any, manifest: String): EventSeq =
      event match {
        case e: EventAdapted => EventSeq.single(e.restored)
        case _               => EventSeq.single(event)
      }
  }

  class PagingReadEventAdapter extends TestReadEventAdapter {
    override def fromJournal(event: Any, manifest: String): EventSeq = event match {
      case EventAdapted("fail")   => throw new IllegalArgumentException("read adapter rejected the row")
      case EventAdapted("drop")   => EventSeq.empty
      case EventAdapted("expand") => EventSeq(EventRestored("first"), EventRestored("second"))
      case other                  => super.fromJournal(other, manifest)
    }
  }

  class TestWriteEventAdapter extends WriteEventAdapter {
    override def manifest(event: Any): String = ""

    override def toJournal(event: Any): Any =
      event match {
        case e: Event                        => e.adapted
        case TaggedEvent(e: Event, tag)      => Tagged(e.adapted, Set(tag))
        case TaggedAsyncEvent(e: Event, tag) => Tagged(e.adapted, Set(tag))
        case _                               => event
      }
  }
}

/**
 * Tests that check persistence queries when event adapter is configured for persisted event.
 */
abstract class EventAdapterTest(config: String) extends QueryTestSpec(config) {
  import EventAdapterTest._

  final val NoMsgTime: FiniteDuration = 100.millis

  it should "apply event adapter when querying events for actor with pid 'my-1'" in withActorSystem { implicit system =>
    val journalOps = new ScalaJdbcReadJournalOperations(system)
    withTestActors() { (actor1, _, _) =>
      journalOps.withEventsByPersistenceId()("my-1", 0) { tp =>
        tp.request(10)
        tp.expectNoMessage(100.millis)

        actor1 ! Event("1")
        tp.expectNext(ExpectNextTimeout, EventEnvelope(Sequence(1), "my-1", 1, EventRestored("1"), timestamp = 0L))
        tp.expectNoMessage(100.millis)

        actor1 ! Event("2")
        tp.expectNext(ExpectNextTimeout, EventEnvelope(Sequence(2), "my-1", 2, EventRestored("2"), timestamp = 0L))
        tp.expectNoMessage(100.millis)
        tp.cancel()
      }
    }
  }

  it should "apply event adapters when querying events by tag from an offset" in withActorSystem { implicit system =>
    val journalOps = new ScalaJdbcReadJournalOperations(system)
    withTestActors(replyToMessages = true) { (actor1, actor2, actor3) =>
      (actor1 ? TaggedEvent(Event("1"), "event")).futureValue
      (actor2 ? TaggedEvent(Event("2"), "event")).futureValue
      (actor3 ? TaggedEvent(Event("3"), "event")).futureValue

      eventually {
        journalOps.countJournal.futureValue shouldBe 3
      }

      journalOps.withEventsByTag(10.seconds)("event", Sequence(1)) { tp =>
        tp.request(Int.MaxValue)
        tp.expectNext(EventEnvelope(Sequence(2), "my-2", 1, EventRestored("2"), timestamp = 0L))
        tp.expectNext(EventEnvelope(Sequence(3), "my-3", 1, EventRestored("3"), timestamp = 0L))
        tp.expectNoMessage(NoMsgTime)

        actor1 ? TaggedEvent(Event("1"), "event")
        tp.expectNext(EventEnvelope(Sequence(4), "my-1", 2, EventRestored("1"), timestamp = 0L))
        tp.cancel()
        tp.expectNoMessage(NoMsgTime)
      }
    }
  }

  it should "apply event adapters when querying current events for actors" in withActorSystem { implicit system =>
    val journalOps = new ScalaJdbcReadJournalOperations(system)
    withTestActors() { (actor1, _, _) =>
      actor1 ! Event("1")
      actor1 ! Event("2")
      actor1 ! Event("3")

      eventually {
        journalOps.countJournal.futureValue shouldBe 3
      }

      journalOps.withCurrentEventsByPersistenceId()("my-1", 1, 1) { tp =>
        tp.request(Int.MaxValue)
          .expectNext(EventEnvelope(Sequence(1), "my-1", 1, EventRestored("1"), timestamp = 0L))
          .expectComplete()
      }

      journalOps.withCurrentEventsByPersistenceId()("my-1", 2, 2) { tp =>
        tp.request(Int.MaxValue)
          .expectNext(EventEnvelope(Sequence(2), "my-1", 2, EventRestored("2"), timestamp = 0L))
          .expectComplete()
      }

      journalOps.withCurrentEventsByPersistenceId()("my-1", 3, 3) { tp =>
        tp.request(Int.MaxValue)
          .expectNext(EventEnvelope(Sequence(3), "my-1", 3, EventRestored("3"), timestamp = 0L))
          .expectComplete()
      }

      journalOps.withCurrentEventsByPersistenceId()("my-1", 2, 3) { tp =>
        tp.request(Int.MaxValue)
          .expectNext(EventEnvelope(Sequence(2), "my-1", 2, EventRestored("2"), timestamp = 0L))
          .expectNext(EventEnvelope(Sequence(3), "my-1", 3, EventRestored("3"), timestamp = 0L))
          .expectComplete()
      }
    }
  }

  it should "apply event adapters when querying all current events by tag" in withActorSystem { implicit system =>
    val journalOps = new ScalaJdbcReadJournalOperations(system)
    withTestActors(replyToMessages = true) { (actor1, actor2, actor3) =>
      (actor1 ? TaggedEvent(Event("1"), "event")).futureValue
      (actor2 ? TaggedEvent(Event("2"), "event")).futureValue
      (actor3 ? TaggedEvent(Event("3"), "event")).futureValue

      eventually {
        journalOps.countJournal.futureValue shouldBe 3
      }

      journalOps.withCurrentEventsByTag()("event", NoOffset) { tp =>
        tp.request(Int.MaxValue)
        tp.expectNextPF { case EventEnvelope(Sequence(1), _, _, EventRestored("1")) => }
        tp.expectNextPF { case EventEnvelope(Sequence(2), _, _, EventRestored("2")) => }
        tp.expectNextPF { case EventEnvelope(Sequence(3), _, _, EventRestored("3")) => }
        tp.expectComplete()
      }

      journalOps.withCurrentEventsByTag()("event", Sequence(0)) { tp =>
        tp.request(Int.MaxValue)
        tp.expectNextPF { case EventEnvelope(Sequence(1), _, _, EventRestored("1")) => }
        tp.expectNextPF { case EventEnvelope(Sequence(2), _, _, EventRestored("2")) => }
        tp.expectNextPF { case EventEnvelope(Sequence(3), _, _, EventRestored("3")) => }
        tp.expectComplete()
      }

      journalOps.withCurrentEventsByTag()("event", Sequence(1)) { tp =>
        tp.request(Int.MaxValue)
        tp.expectNextPF { case EventEnvelope(Sequence(2), _, _, EventRestored("2")) => }
        tp.expectNextPF { case EventEnvelope(Sequence(3), _, _, EventRestored("3")) => }
        tp.expectComplete()
      }

      journalOps.withCurrentEventsByTag()("event", Sequence(2)) { tp =>
        tp.request(Int.MaxValue)
        tp.expectNextPF { case EventEnvelope(Sequence(3), _, _, EventRestored("3")) => }
        tp.expectComplete()
      }

      journalOps.withCurrentEventsByTag()("event", Sequence(3)) { tp =>
        tp.request(Int.MaxValue)
        tp.expectComplete()
      }
    }
  }
}

class H2ScalaEventAdapterTest extends EventAdapterTest("h2-application.conf") with H2Cleaner

abstract class TagQueryAdapterPagingTest(config: String, rangeFactor: Int)
    extends QueryTestSpec(
      config,
      Map(
        "jdbc-read-journal.max-buffer-size" -> ConfigValueFactory.fromAnyRef(2),
        "jdbc-read-journal.events-by-tag-buffer-sizes-per-query" -> ConfigValueFactory.fromAnyRef(rangeFactor),
        "jdbc-journal.event-adapters.test-read-event-adapter" -> ConfigValueFactory.fromAnyRef(
          classOf[EventAdapterTest.PagingReadEventAdapter].getName))) {
  import EventAdapterTest._

  private def withTaggedRows(values: String*)(
      check: JdbcReadJournal => Unit): Unit = withActorSystem { implicit system =>
    val journal = PersistenceQuery(system).readJournalFor[JdbcReadJournal](JdbcReadJournal.Identifier)
    withTestActors(replyToMessages = true) { (actor, _, _) =>
      values.foreach { value => (actor ? TaggedEvent(Event(value), "paged")).futureValue }
      // Make the first query see all commits, rather than testing the sequence actor's polling schedule.
      eventually {
        (journal.journalSequenceActor ? GetMaxOrderingId).futureValue shouldBe MaxOrderingId(values.size.toLong)
      }
      check(journal)
    }
  }

  it should "read past a full page that expands into more envelopes than the SQL limit" in {
    withTaggedRows("expand", "keep", "end") { journal =>
      implicit val system = journal.system
      val events = journal.currentEventsByTag("paged", NoOffset).runWith(Sink.seq).futureValue
      events.map(e => (e.offset, e.event)) shouldBe Seq(
        Sequence(1) -> EventRestored("first"),
        Sequence(1) -> EventRestored("second"),
        Sequence(2) -> EventRestored("keep"),
        Sequence(3) -> EventRestored("end"))
    }
  }

  it should "read past a full page dropped by the adapter in a current tag query" in {
    withTaggedRows("drop", "drop", "third", "fourth", "fifth") { journal =>
      implicit val system = journal.system
      val events = journal.currentEventsByTag("paged", NoOffset).runWith(Sink.seq).futureValue
      events.map(e => (e.offset, e.event)) shouldBe Seq(
        Sequence(3) -> EventRestored("third"),
        Sequence(4) -> EventRestored("fourth"),
        Sequence(5) -> EventRestored("fifth"))
    }
  }

  it should "fail a tag page before emitting its first envelope when a later row cannot be adapted" in {
    withTaggedRows("keep", "fail") { journal =>
      implicit val system = journal.system
      val failure = journal.currentEventsByTag("paged", NoOffset).runWith(Sink.head).failed.futureValue
      failure shouldBe a[IllegalArgumentException]
      failure.getMessage shouldBe "read adapter rejected the row"
    }
  }

  it should "not skip existing rows in a live tag query when the adapter drops the first page" in {
    withTaggedRows("drop", "drop", "third", "fourth", "fifth") { journal =>
      implicit val system = journal.system
      val event =
        journal.eventsByTag("paged", NoOffset).completionTimeout(ExpectNextTimeout).runWith(Sink.head).futureValue
      (event.offset, event.event) shouldBe (Sequence(3), EventRestored("third"))
    }
  }
}

class H2TagQueryAdapterPagingTest extends TagQueryAdapterPagingTest("h2-application.conf", rangeFactor = 0)
    with H2Cleaner
class H2LimitedTagQueryAdapterPagingTest extends TagQueryAdapterPagingTest("h2-application.conf", rangeFactor = 2)
    with H2Cleaner
