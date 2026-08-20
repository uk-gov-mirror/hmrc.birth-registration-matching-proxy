/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.brm.utils

import org.mockito.Mockito

import scala.reflect.ClassTag

/** Stands in for org.scalatestplus.mockito.MockitoSugar so the tests depend on Mockito directly.
  *
  * It keeps the `mock[T]` form the suites already use, rather than spelling out `Mockito.mock(classOf[T])` at
  * every call site. Mix the trait into a suite, or import `MockitoHelper.mock` where mixing in is awkward.
  */
trait MockitoHelper {

  def mock[T <: AnyRef](using classTag: ClassTag[T]): T =
    Mockito.mock(classTag.runtimeClass.asInstanceOf[Class[T]])

}

object MockitoHelper extends MockitoHelper
