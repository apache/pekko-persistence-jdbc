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

package org.apache.pekko.persistence.jdbc.integration

import java.sql.{ Connection, DriverManager, PreparedStatement, SQLException, Statement }
import java.util.UUID

import scala.io.{ Codec, Source }
import scala.util.Using

import com.typesafe.config.ConfigFactory
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

class SqlServerEventTag20MigrationSpec extends AnyWordSpec with Matchers {

  private val collation = "Latin1_General_100_CI_AS"

  "The SQL Server 2.0 event tag migration" must {
    "preserve Unicode rows from a 1.4 schema and replace the legacy keys" in {
      withTemporaryDatabase { db =>
        val first = "订单-雪"
        val second = "目录-竹"
        val sharedTag = "地区-北"
        val secondTag = "测试-青"
        val newTag = "追加-蓝"

        execute(db, schemaResource("schema/sqlserver/v1.4.0-event-tag-schema.sql"))

        insertJournal(db, first, 23L)
        insertJournal(db, second, 23L)
        insertJournal(db, first, 42L)
        insertLegacyTag(db, 1L, sharedTag)
        insertLegacyTag(db, 1L, secondTag)
        insertLegacyTag(db, 2L, sharedTag)
        insertLegacyTag(db, 3L, sharedTag)

        execute(db, schemaResource("schema/sqlserver/migration-2.0.0/sqlserver-event-tag-migration.sql"))

        val migrated = Vector(
          (Some(1L), first, 23L, sharedTag),
          (Some(1L), first, 23L, secondTag),
          (Some(2L), second, 23L, sharedTag),
          (Some(3L), first, 42L, sharedTag))
        readTags(db) should contain theSameElementsAs migrated

        val duplicate = intercept[SQLException](insertTag(db, first, 23L, sharedTag))
        duplicate.getErrorCode shouldBe 2627

        val missingParent = intercept[SQLException](insertTag(db, first, 99L, sharedTag))
        missingParent.getErrorCode shouldBe 547

        // The new write path can omit the old event_id, but the new foreign key must still cascade.
        insertTag(db, first, 23L, newTag)
        readTags(db) should contain theSameElementsAs (migrated :+ ((None, first, 23L, newTag)))
        execute(db, """DELETE FROM dbo.event_journal WHERE ordering = 1""")
        readTags(db) should contain theSameElementsAs migrated.drop(2)
      }
    }
  }

  private def schemaResource(path: String): String =
    Using.resource(Source.fromResource(path)(Codec.UTF8))(_.mkString)

  private def withTemporaryDatabase(f: Connection => Unit): Unit = {
    val (url, user, password) = adminConnectionSettings()
    def connect(): Connection = DriverManager.getConnection(url + ";loginTimeout=10;", user, password)

    Using.resource(connect()) { admin =>
      admin.getCatalog shouldBe "master"
      Using.resource(new TemporaryDatabase(admin)) { database =>
        Using.resource(connect()) { db =>
          db.setCatalog(database.name)
          db.getCatalog shouldBe database.name
          withStatement(db) { statement =>
            Using.resource(
              statement.executeQuery("SELECT CAST(DATABASEPROPERTYEX(DB_NAME(), 'Collation') AS nvarchar(128))")) {
              rows =>
                rows.next() shouldBe true
                rows.getString(1) shouldBe collation
            }
          }
          f(db)
        }
      }
    }
  }

  private def adminConnectionSettings(): (String, String, String) = {
    val prefix = "PEKKO_SQLSERVER_MIGRATION_TEST_ADMIN_"
    val instructions = s"Set ${prefix}URL, ${prefix}USER and ${prefix}PASSWORD for a disposable SQL Server."
    val explicit = (sys.env.get(prefix + "URL"), sys.env.get(prefix + "USER"), sys.env.get(prefix + "PASSWORD"))
    explicit match {
      case (Some(url), Some(user), Some(password))                               => (url, user, password)
      case (None, None, None) if !sys.env.get("GITHUB_ACTIONS").contains("true") =>
        cancel(s"The migration test creates and drops a database. $instructions")
      case (None, None, None) =>
        val settings = ConfigFactory.load("sqlserver-application.conf").getConfig("slick.db")
        val fixtureUrl = "jdbc:sqlserver://localhost:1433;databaseName=docker;integratedSecurity=false;encrypt=false;"
        require(settings.getString("url") == fixtureUrl, s"Unexpected SQL Server CI fixture. $instructions")
        val adminUrl = "jdbc:sqlserver://localhost:1433;databaseName=master;integratedSecurity=false;encrypt=false;"
        (adminUrl, "sa", settings.getString("password"))
      case _ =>
        fail(instructions)
    }
  }

  private final class TemporaryDatabase(admin: Connection) extends AutoCloseable {
    val name: String = "pekko_tag_migration_" + UUID.randomUUID().toString.replace("-", "")
    execute(admin, s"CREATE DATABASE [$name] COLLATE $collation")

    override def close(): Unit = execute(admin, s"DROP DATABASE [$name]")
  }

  private def withStatement[A](db: Connection)(f: Statement => A): A =
    Using.resource(db.createStatement()) { statement =>
      statement.setQueryTimeout(30)
      f(statement)
    }

  private def execute(db: Connection, sql: String): Unit =
    withStatement(db) { statement =>
      // Drain the complete batch so a server error after an earlier update count also fails the test.
      var resultSet = statement.execute(sql)
      while (resultSet || statement.getUpdateCount != -1)
        resultSet = statement.getMoreResults
    }

  private def insert(db: Connection, sql: String)(bind: PreparedStatement => Unit): Unit =
    Using.resource(db.prepareStatement(sql)) { statement =>
      statement.setQueryTimeout(30)
      bind(statement)
      statement.executeUpdate() shouldBe 1
    }

  private def insertJournal(db: Connection, pid: String, sequenceNumber: Long): Unit =
    insert(
      db,
      """INSERT INTO dbo.event_journal
        |  (persistence_id, sequence_number, writer, write_timestamp, adapter_manifest,
        |   event_payload, event_ser_id, event_ser_manifest)
        |VALUES (?, ?, N'migration-test', 0, N'', 0x2A, 1, N'')""".stripMargin) { statement =>
      statement.setNString(1, pid)
      statement.setLong(2, sequenceNumber)
    }

  private def insertLegacyTag(db: Connection, eventId: Long, tag: String): Unit =
    insert(db, "INSERT INTO dbo.event_tag (event_id, tag) VALUES (?, ?)") { statement =>
      statement.setLong(1, eventId)
      statement.setNString(2, tag)
    }

  private def insertTag(db: Connection, pid: String, sequenceNumber: Long, tag: String): Unit =
    insert(db, "INSERT INTO dbo.event_tag (persistence_id, sequence_number, tag) VALUES (?, ?, ?)") { statement =>
      statement.setNString(1, pid)
      statement.setLong(2, sequenceNumber)
      statement.setNString(3, tag)
    }

  private def readTags(db: Connection): Vector[(Option[Long], String, Long, String)] =
    withStatement(db) { statement =>
      Using.resource(
        statement.executeQuery("SELECT event_id, persistence_id, sequence_number, tag FROM dbo.event_tag")) {
        rows =>
          val tags = Vector.newBuilder[(Option[Long], String, Long, String)]
          while (rows.next()) {
            val eventId = rows.getLong(1)
            val legacyId = if (rows.wasNull()) None else Some(eventId)
            tags += ((legacyId, rows.getNString(2), rows.getLong(3), rows.getNString(4)))
          }
          tags.result()
      }
    }
}
