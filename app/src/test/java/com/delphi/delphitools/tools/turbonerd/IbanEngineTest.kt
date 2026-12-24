package com.delphi.delphitools.tools.turbonerd

import com.delphi.delphitools.tools.turbonerd.IbanPartKind.Account
import com.delphi.delphitools.tools.turbonerd.IbanPartKind.Bank
import com.delphi.delphitools.tools.turbonerd.IbanPartKind.Branch
import com.delphi.delphitools.tools.turbonerd.IbanPartKind.Check
import com.delphi.delphitools.tools.turbonerd.IbanPartKind.Country
import com.delphi.delphitools.tools.turbonerd.IbanPartKind.Other
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IbanEngineTest {
    private val engine = IbanEngine.parse(File("src/main/assets/iban-countries.json").readText())
    private val table = listOf(
        GermanBank("37040044", "COBADEFFXXX", "Commerzbank Köln", "Köln"),
        GermanBank("10010010", "PBNKDEFFXXX", "Postbank Ndl Deutsche Bank", "Berlin"),
        GermanBank("30040000", "COBADEFFXXX", "Commerzbank Düsseldorf", "Düsseldorf"),
        GermanBank("20040000", "COBADEHHXXX", "Commerzbank Hamburg", "Hamburg"),
    )
    private val german = "DE89 3704 0044 0532 0130 00"

    private fun errors(iban: String) = engine.ibanReport(iban).errors

    @Test
    fun shapes() {
        assertEquals("DE89370400440532013000", IbanEngine.electronic("de89 3704-0044.0532 0130 00"))
        assertEquals(IbanInput.Iban, engine.kind(german))
        for (bic in listOf("cobadeffxxx", "COBADEFF")) assertEquals(IbanInput.Bic, engine.kind(bic))
        for (search in listOf("Postbank", "37040044")) assertEquals(IbanInput.Search, engine.kind(search))
        assertEquals(IbanInput.Empty, engine.kind("  "))
    }

    @Test
    fun checkDigits() {
        assertEquals(1, IbanEngine.mod97("DE89370400440532013000"))
        assertEquals(1, IbanEngine.mod97("GB82WEST12345698765432"))
        assertNotEquals(1, IbanEngine.mod97("DE12370400440532013000"))
        assertEquals("89", IbanEngine.expectedCheck("DE00370400440532013000"))
        assertEquals("91", IbanEngine.expectedCheck("NL00ABNA0417164300"))
    }

    @Test
    fun parts() {
        fun kinds(iban: String) = engine.parts(iban).map { it.kind }
        fun texts(iban: String) = engine.parts(iban).map { it.text }
        assertEquals(listOf(Country, Check, Bank, Branch, Account), kinds("FR1420041010050500013M02606"))
        assertEquals(listOf("FR", "14", "20041", "01005", "0500013M02606"), texts("FR1420041010050500013M02606"))
        assertEquals(listOf(Country, Check, Other, Bank, Branch, Account), kinds("IT60X0542811101000000123456"))
        assertEquals(listOf(Country, Check, Bank), kinds("DE8937"))
        assertEquals(listOf("DE", "89", "37"), texts("DE8937"))
    }

    @Test
    fun ibanReport() {
        val report = engine.ibanReport(german)
        assertTrue(report.valid && report.sepa)
        assertEquals(german, report.print)
        assertEquals("37040044", report.bank)
        assertEquals("Germany", IbanEngine.countryName("DE"))
        val wrong = engine.ibanReport("DE12370400440532013000")
        assertEquals("89", wrong.expectedCheck)
        assertEquals(listOf(IbanFailure.WrongCheck), wrong.errors)
    }

    @Test
    fun bicReport() {
        val bic = engine.bicReport("COBADEFF")
        assertTrue(bic.valid)
        assertFalse(bic.test)
        assertEquals("XXX", bic.branch)
        assertEquals("DE", bic.country)
        assertEquals(listOf("COBA", "DE", "FF"), bic.parts.map { it.text })
        assertTrue(engine.bicReport("COBADEF0XXX").test)
    }

    @Test
    fun banks() {
        for (bic in listOf("COBADEFFXXX", "COBADEFF")) assertEquals(listOf("37040044", "30040000"), IbanEngine.byBic(table, bic).map { it.code })
        assertEquals(listOf("20040000"), IbanEngine.search(table, "commerzbank hamburg").map { it.code })
        assertEquals(listOf("10010010"), IbanEngine.search(table, "1001").map { it.code })
        assertTrue(IbanEngine.search(table, "").isEmpty())
        val bundled = IbanEngine.parseBanks(File("src/main/assets/de-banks.json").readText())
        assertEquals("COBADEFFXXX", bundled.first { it.code == "37040044" }.bic)
    }

    // ibantools 4.5.4: one valid IBAN per national check, then its last digit raised with the IBAN check made good again
    @Test
    fun nationalChecks() {
        val valid = "BE68539007547034 NO9386011117947 PL61109010140000071219812874 ES9121000418450200051332 HR1210010051863000160 " +
            "CZ6508000000192000145399 SK3112000000198742637541 EE382200221020145685 FR1420041010050500013M02606 " +
            "HU42117730161111101800000000 PT50000201231234567890154 SI56263300012039086 ME25505000012345678951 MK07250120000058984 " +
            "RS35260005601001611379 BA391290079401028494 MC5811222000010123456789030 IT60X0542811101000000123456 " +
            "GB82WEST12345698765432 CH9300762011623852957"
        for (iban in valid.split(" ")) assertEquals(iban, emptyList<IbanFailure>(), errors(iban))
        val national = "BE41539007547035 NO6686011117948 ES6421000418450200051333 HR8210010051863000161 CZ1708000000192000145390 " +
            "SK0412000000198742637542 EE112200221020145686 FR8420041010050500013M02607 HU15117730161111101800000001 " +
            "PT23000201231234567890155 SI29263300012039087 ME95505000012345678952 MK77250120000058985 RS84260005601001611370 " +
            "BA121290079401028495 MC3111222000010123456789031"
        for (iban in national.split(" ")) assertEquals(iban, listOf(IbanFailure.NationalCheck), errors(iban))
        assertTrue(errors("PL34109010140000071219812875").isEmpty())
    }

    @Test
    fun failures() {
        val (length, format, wrong) = listOf(IbanFailure.WrongLength, IbanFailure.WrongFormat, IbanFailure.WrongCheck)
        assertEquals(listOf(length, format, wrong), errors("DE89370400440532013000X"))
        assertEquals(listOf(IbanFailure.UnknownCountry), errors("XX89370400440532013000"))
        assertEquals(listOf(IbanFailure.CheckNotDigits, wrong), errors("DEAB370400440532013000"))
        assertEquals(listOf(length, format, IbanFailure.NationalCheck, wrong), errors("BE6853900754703"))
        assertEquals(listOf(length, format, IbanFailure.NationalCheck, IbanFailure.CheckNotDigits, wrong), errors("NOABCDE"))
    }

    @Test
    fun check() {
        // a lower-case name shaped like a BIC still searches
        val named = IbanCheck(engine, "postbank", table)
        assertEquals(IbanInput.Bic, named.kind)
        assertNull(named.bic)
        assertTrue(named.listed)
        assertEquals(listOf("10010010"), named.found.map { it.code })
        val found = IbanCheck(engine, german, table)
        assertEquals("COBADEFFXXX", found.ibanBic)
        assertEquals(true, found.ibanBicReport?.valid)
        assertEquals("Commerzbank Köln", found.bankTiles?.get(2)?.value)
        assertEquals(setOf(Check), IbanCheck(engine, "DE12 3704 0044 0532 0130 00", table).failed)
    }

    @Test
    fun barsSitOverTypedColumns() {
        val bars = IbanBar.of(german, engine.parts(IbanEngine.electronic(german)), emptySet())
        assertEquals(listOf(0 to 2, 2 to 4, 5 to 14, 15 to 27), bars.map { it.first to it.end })
    }
}
