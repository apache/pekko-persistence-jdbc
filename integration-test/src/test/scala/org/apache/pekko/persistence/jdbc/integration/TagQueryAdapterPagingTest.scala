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

import org.apache.pekko.persistence.jdbc.query.{
  MariaDBCleaner,
  MysqlCleaner,
  OracleCleaner,
  PostgresCleaner,
  SqlServerCleaner,
  TagQueryAdapterPagingTest
}

class PostgresTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("postgres-application.conf", rangeFactor = 0)
    with PostgresCleaner

class PostgresLimitedTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("postgres-application.conf", rangeFactor = 2)
    with PostgresCleaner

class MySQLTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("mysql-application.conf", rangeFactor = 0)
    with MysqlCleaner

class MySQLLimitedTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("mysql-application.conf", rangeFactor = 2)
    with MysqlCleaner

class MariaDBTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("mariadb-application.conf", rangeFactor = 0)
    with MariaDBCleaner

class MariaDBLimitedTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("mariadb-application.conf", rangeFactor = 2)
    with MariaDBCleaner

class OracleTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("oracle-application.conf", rangeFactor = 0)
    with OracleCleaner

class OracleLimitedTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("oracle-application.conf", rangeFactor = 2)
    with OracleCleaner

class SqlServerTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("sqlserver-application.conf", rangeFactor = 0)
    with SqlServerCleaner

class SqlServerLimitedTagQueryAdapterPagingTest
    extends TagQueryAdapterPagingTest("sqlserver-application.conf", rangeFactor = 2)
    with SqlServerCleaner
