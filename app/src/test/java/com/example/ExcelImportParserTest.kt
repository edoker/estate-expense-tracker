package com.example

import com.example.data.model.Expense
import com.example.data.model.ProjectMember
import com.example.data.util.ExcelImportParseResult
import com.example.data.util.ExcelImportParser
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExcelImportParserTest {

    private val projectMembers = mapOf(
        "uid_vgx" to ProjectMember(name = "vgx", email = "vgx@example.com", role = "admin"),
        "uid_rahul" to ProjectMember(name = "Rahul Sharma", email = "rahul@example.com", role = "member")
    )

    @Test
    fun parsesValidExportFormatWithTopSummaryRowsAndCurrencyStrings() {
        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
    <row r="1"><c r="A1" t="inlineStr"><is><t>PARTNER LEDGER REPORT - Site A</t></is></c></row>
    <row r="2"><c r="A2" t="inlineStr"><is><t>Period: All Time</t></is></c></row>
    <row r="5">
      <c r="A5" t="inlineStr"><is><t>Date</t></is></c>
      <c r="B5" t="inlineStr"><is><t>Type</t></is></c>
      <c r="C5" t="inlineStr"><is><t>Party / Description</t></is></c>
      <c r="D5" t="inlineStr"><is><t>Mode</t></is></c>
      <c r="E5" t="inlineStr"><is><t>Paid By</t></is></c>
      <c r="F5" t="inlineStr"><is><t>Notes / Memo</t></is></c>
      <c r="G5" t="inlineStr"><is><t>Tags</t></is></c>
      <c r="H5" t="inlineStr"><is><t>Received (₹)</t></is></c>
      <c r="I5" t="inlineStr"><is><t>Paid (₹)</t></is></c>
    </row>
    <row r="6">
      <c r="A6" t="inlineStr"><is><t>28 Nov 2026</t></is></c>
      <c r="B6" t="inlineStr"><is><t>YOU GAVE</t></is></c>
      <c r="C6" t="inlineStr"><is><t>labour suresh</t></is></c>
      <c r="D6" t="inlineStr"><is><t>UPI</t></is></c>
      <c r="E6" t="inlineStr"><is><t>VGX</t></is></c>
      <c r="F6" t="inlineStr"><is><t></t></is></c>
      <c r="G6" t="inlineStr"><is><t>#labour, #site-a</t></is></c>
      <c r="H6"/>
      <c r="I6" t="inlineStr"><is><t>₹1,000.00</t></is></c>
    </row>
    <row r="7">
      <c r="A7" t="inlineStr"><is><t>29/11/2026</t></is></c>
      <c r="B7" t="inlineStr"><is><t>YOU GOT</t></is></c>
      <c r="C7" t="inlineStr"><is><t>Client Payment</t></is></c>
      <c r="D7"/>
      <c r="E7" t="inlineStr"><is><t>rahul sharma</t></is></c>
      <c r="F7" t="inlineStr"><is><t>Milestone 1</t></is></c>
      <c r="G7" t="inlineStr"><is><t>#advance</t></is></c>
      <c r="H7"><v>5000.5</v></c>
      <c r="I7"/>
    </row>
  </sheetData>
</worksheet>"""

        val xlsxBytes = buildXlsxBytes(sheetXml = sheetXml)
        val result = ExcelImportParser.parseAndValidate(
            inputStream = ByteArrayInputStream(xlsxBytes),
            members = projectMembers,
            existingProjectTags = listOf("labour"),
            existingExpenses = emptyList()
        )

        assertTrue("Expected success, got $result", result is ExcelImportParseResult.Success)
        val success = result as ExcelImportParseResult.Success
        assertEquals(2, success.rows.size)
        assertEquals(1000.0, success.totalGave, 0.001)
        assertEquals(5000.5, success.totalGot, 0.001)
        assertEquals(1, success.gaveCount)
        assertEquals(1, success.gotCount)

        // Row 6: case-insensitive match for VGX -> uid_vgx
        val row1 = success.rows[0]
        assertEquals("GAVE", row1.type)
        assertEquals("labour suresh", row1.supplierName)
        assertEquals("UPI", row1.paymentMode)
        assertEquals("uid_vgx", row1.paidByUid)
        assertEquals(listOf("labour", "site-a"), row1.tags)
        assertEquals(1000.0, row1.amount, 0.001)
        assertEquals("2026-11-28", SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(row1.date.toDate()))

        // Row 7: blank mode defaults to UPI; rahul sharma -> uid_rahul
        val row2 = success.rows[1]
        assertEquals("GOT", row2.type)
        assertEquals("UPI", row2.paymentMode)
        assertEquals("uid_rahul", row2.paidByUid)
        assertEquals(listOf("advance"), row2.tags)
        assertEquals(5000.5, row2.amount, 0.001)

        // New tags to auto-create should exclude existing "labour"
        assertEquals(listOf("advance", "site-a"), success.newTagsToCreate)
        assertTrue(success.duplicateRowNumbers.isEmpty())
    }

    @Test
    fun parsesSharedStringsAndExcelSerialDateCells() {
        // Excel serial 46354 = 2026-11-28 (1899-12-30 + 46354 days)
        val sharedStringsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="12" uniqueCount="12">
  <si><t>Date</t></si>
  <si><t>Type</t></si>
  <si><t>Party / Description</t></si>
  <si><t>Mode</t></si>
  <si><t>Paid By</t></si>
  <si><t>Notes / Memo</t></si>
  <si><t>Tags</t></si>
  <si><t>Received (₹)</t></si>
  <si><t>Paid (₹)</t></si>
  <si><t>YOU GAVE</t></si>
  <si><t>Cement Dealer</t></si>
  <si><t>vgx</t></si>
</sst>"""

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <cellXfs count="2">
    <xf numFmtId="0"/>
    <xf numFmtId="14"/>
  </cellXfs>
</styleSheet>"""

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
    <row r="1">
      <c r="A1" t="s"><v>0</v></c>
      <c r="B1" t="s"><v>1</v></c>
      <c r="C1" t="s"><v>2</v></c>
      <c r="D1" t="s"><v>3</v></c>
      <c r="E1" t="s"><v>4</v></c>
      <c r="F1" t="s"><v>5</v></c>
      <c r="G1" t="s"><v>6</v></c>
      <c r="H1" t="s"><v>7</v></c>
      <c r="I1" t="s"><v>8</v></c>
    </row>
    <row r="2">
      <c r="A2" s="1"><v>46354</v></c>
      <c r="B2" t="s"><v>9</v></c>
      <c r="C2" t="s"><v>10</v></c>
      <c r="D2" t="inlineStr"><is><t>netbanking</t></is></c>
      <c r="E2" t="s"><v>11</v></c>
      <c r="I2"><v>2500</v></c>
    </row>
  </sheetData>
</worksheet>"""

        val xlsxBytes = buildXlsxBytes(
            sheetXml = sheetXml,
            sharedStringsXml = sharedStringsXml,
            stylesXml = stylesXml
        )
        val result = ExcelImportParser.parseAndValidate(
            inputStream = ByteArrayInputStream(xlsxBytes),
            members = projectMembers,
            existingProjectTags = emptyList(),
            existingExpenses = emptyList()
        )

        assertTrue("Expected success, got $result", result is ExcelImportParseResult.Success)
        val success = result as ExcelImportParseResult.Success
        assertEquals(1, success.rows.size)
        assertEquals("2026-11-28", SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(success.rows[0].date.toDate()))
        assertEquals("Netbanking", success.rows[0].paymentMode)
        assertEquals(2500.0, success.rows[0].amount, 0.001)
    }

    @Test
    fun rejectsUnknownMemberAbbreviationAndInvalidDateAndModeAndAmountMismatch() {
        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
    <row r="1">
      <c r="A1" t="inlineStr"><is><t>Date</t></is></c>
      <c r="B1" t="inlineStr"><is><t>Type</t></is></c>
      <c r="C1" t="inlineStr"><is><t>Party / Description</t></is></c>
      <c r="D1" t="inlineStr"><is><t>Mode</t></is></c>
      <c r="E1" t="inlineStr"><is><t>Paid By</t></is></c>
      <c r="F1" t="inlineStr"><is><t>Notes / Memo</t></is></c>
      <c r="G1" t="inlineStr"><is><t>Tags</t></is></c>
      <c r="H1" t="inlineStr"><is><t>Received (₹)</t></is></c>
      <c r="I1" t="inlineStr"><is><t>Paid (₹)</t></is></c>
    </row>
    <row r="2">
      <c r="A2" t="inlineStr"><is><t>31 Feb 2026</t></is></c>
      <c r="B2" t="inlineStr"><is><t>YOU GAVE</t></is></c>
      <c r="C2" t="inlineStr"><is><t>labour suresh</t></is></c>
      <c r="D2" t="inlineStr"><is><t>Bitcoin</t></is></c>
      <c r="E2" t="inlineStr"><is><t>vg</t></is></c>
      <c r="H2"><v>500</v></c>
      <c r="I2"/>
    </row>
  </sheetData>
</worksheet>"""

        val xlsxBytes = buildXlsxBytes(sheetXml = sheetXml)
        val result = ExcelImportParser.parseAndValidate(
            inputStream = ByteArrayInputStream(xlsxBytes),
            members = projectMembers,
            existingProjectTags = emptyList(),
            existingExpenses = emptyList()
        )

        assertTrue(result is ExcelImportParseResult.ValidationFailure)
        val errors = (result as ExcelImportParseResult.ValidationFailure).errors
        assertTrue("Should flag invalid date", errors.any { it.rowNumber == 2 && it.column == "Date" })
        assertTrue("Should flag invalid mode", errors.any { it.rowNumber == 2 && it.column == "Mode" })
        assertTrue("Should flag non-existent member 'vg'", errors.any { it.rowNumber == 2 && it.column == "Paid By" && it.message.contains("does not exist") })
        assertTrue("Should flag YOU GAVE amount placed in Received", errors.any { it.rowNumber == 2 && it.column == "Paid (₹)" })
    }

    @Test
    fun detectsPotentialDuplicatesWithoutBlockingImport() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 28, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val existingExpense = Expense(
            id = "exp_1",
            supplierName = "Labour Suresh",
            amount = 1000.0,
            date = Timestamp(cal.time),
            paidByUid = "uid_vgx",
            type = "GAVE",
            paymentMode = "UPI",
            isDeleted = false
        )

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
    <row r="1">
      <c r="A1" t="inlineStr"><is><t>Date</t></is></c>
      <c r="B1" t="inlineStr"><is><t>Type</t></is></c>
      <c r="C1" t="inlineStr"><is><t>Party / Description</t></is></c>
      <c r="D1" t="inlineStr"><is><t>Mode</t></is></c>
      <c r="E1" t="inlineStr"><is><t>Paid By</t></is></c>
      <c r="H1" t="inlineStr"><is><t>Received (₹)</t></is></c>
      <c r="I1" t="inlineStr"><is><t>Paid (₹)</t></is></c>
    </row>
    <row r="2">
      <c r="A2" t="inlineStr"><is><t>28 Nov 2026</t></is></c>
      <c r="B2" t="inlineStr"><is><t>YOU GAVE</t></is></c>
      <c r="C2" t="inlineStr"><is><t>labour suresh</t></is></c>
      <c r="D2" t="inlineStr"><is><t>UPI</t></is></c>
      <c r="E2" t="inlineStr"><is><t>vgx</t></is></c>
      <c r="I2"><v>1000</v></c>
    </row>
    <row r="3">
      <c r="A3" t="inlineStr"><is><t>28 Nov 2026</t></is></c>
      <c r="B3" t="inlineStr"><is><t>YOU GAVE</t></is></c>
      <c r="C3" t="inlineStr"><is><t>Sand Supplier</t></is></c>
      <c r="D3" t="inlineStr"><is><t>Cash</t></is></c>
      <c r="E3" t="inlineStr"><is><t>vgx</t></is></c>
      <c r="I3"><v>2500</v></c>
    </row>
  </sheetData>
</worksheet>"""

        val result = ExcelImportParser.parseAndValidate(
            inputStream = ByteArrayInputStream(buildXlsxBytes(sheetXml = sheetXml)),
            members = projectMembers,
            existingProjectTags = emptyList(),
            existingExpenses = listOf(existingExpense)
        )

        assertTrue(result is ExcelImportParseResult.Success)
        val success = result as ExcelImportParseResult.Success
        assertEquals(listOf(2), success.duplicateRowNumbers)
        assertTrue(success.rows[0].isPotentialDuplicate)
        assertFalse(success.rows[1].isPotentialDuplicate)
    }

    @Test
    fun rejectsNonXlsxInvalidBytesWithHelpfulMessage() {
        val result = ExcelImportParser.parseAndValidate(
            inputStream = ByteArrayInputStream("Date,Type,Party\n28 Nov 2026,YOU GAVE,Test".toByteArray()),
            members = projectMembers,
            existingProjectTags = emptyList(),
            existingExpenses = emptyList()
        )

        assertTrue(result is ExcelImportParseResult.ValidationFailure)
        val errors = (result as ExcelImportParseResult.ValidationFailure).errors
        assertEquals(1, errors.size)
        assertEquals("File", errors.first().column)
    }

    private fun buildXlsxBytes(
        sheetXml: String,
        sharedStringsXml: String? = null,
        stylesXml: String? = null
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            fun add(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
            add(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""
            )
            add(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
            )
            add("xl/worksheets/sheet1.xml", sheetXml)
            if (sharedStringsXml != null) add("xl/sharedStrings.xml", sharedStringsXml)
            if (stylesXml != null) add("xl/styles.xml", stylesXml)
        }
        return out.toByteArray()
    }
}
