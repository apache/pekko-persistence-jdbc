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

package org.apache.pekko.persistence.jdbc.testkit.internal

import java.io.InputStreamReader
import java.nio.charset.StandardCharsets.UTF_8
import java.sql.DriverManager

import scala.util.Using

import org.h2.tools.RunScript
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

class H2SchemaScriptSpec extends AnyWordSpec with Matchers {

  "The packaged H2 create script" must {
    "allow a second execution on a populated schema" in {
      Using.Manager { use =>
        val conn = use(DriverManager.getConnection("jdbc:h2:mem:"))
        val statement = use(conn.createStatement())

        // Execute the shipped script as a user would, letting SQL errors reach the test.
        def createSchema(): Unit =
          Using.resource(new InputStreamReader(getClass.getResourceAsStream("/schema/h2/h2-create-schema.sql"),
            UTF_8)) {
            reader =>
              val _ = RunScript.execute(conn, reader)
          }

        createSchema()
        statement.executeUpdate(
          """INSERT INTO "durable_state" ("persistence_id", "revision", "state_payload", "state_serial_id", "state_timestamp")
            |VALUES ('kept', 3, X'2A', 1, 1234)""".stripMargin) shouldBe 1

        createSchema()
        val row = use(statement.executeQuery(
          """SELECT "revision", "state_payload", "global_offset" FROM "durable_state" WHERE "persistence_id" = 'kept'"""))
        row.next() shouldBe true
        row.getLong(1) shouldBe 3L
        row.getBytes(2).toList shouldBe List(0x2A.toByte)
        row.getLong(3) shouldBe 1L
      }.get
    }
  }
}
