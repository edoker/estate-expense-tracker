package com.example.data.util

import android.content.Context
import com.example.data.model.ProjectMember
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a ready-to-fill Sample Import Template (.xlsx) pre-populated with exact
 * ledger column headers, two realistic example rows using the current project's member name,
 * and a second "Guide & Members" reference sheet listing valid project member names,
 * allowed payment modes, and accepted date formats.
 */
object ExcelTemplateGenerator {

    fun generateTemplate(
        context: Context,
        projectName: String,
        members: Map<String, ProjectMember>,
        currentUserName: String
    ): File {
        val reportsDir = File(context.cacheDir, "reports")
        if (!reportsDir.exists()) {
            reportsDir.mkdirs()
        }

        val cleanProject = projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Project" }
        val outputFile = File(reportsDir, "SpendSync_Import_Template_${cleanProject}.xlsx")

        val validMemberNames = members.values
            .map { ExcelImportParser.resolveMemberDisplayName(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sortedBy { it.lowercase(Locale.ENGLISH) }

        val samplePayer = currentUserName.trim().takeIf { name ->
            validMemberNames.any { it.equals(name, ignoreCase = true) }
        } ?: validMemberNames.firstOrNull() ?: "Partner"

        val todayStr = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(Date())

        val importSheetXml = buildImportSheetXml(todayStr, samplePayer)
        val guideSheetXml = buildGuideSheetXml(projectName, validMemberNames, todayStr)

        FileOutputStream(outputFile).use { fos ->
            ZipOutputStream(fos).use { zos ->
                writeZipEntry(zos, "[Content_Types].xml", buildContentTypesXml())
                writeZipEntry(zos, "_rels/.rels", buildRootRelsXml())
                writeZipEntry(zos, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml())
                writeZipEntry(zos, "xl/workbook.xml", buildWorkbookXml())
                writeZipEntry(zos, "xl/styles.xml", buildStylesXml())
                writeZipEntry(zos, "xl/worksheets/sheet1.xml", importSheetXml)
                writeZipEntry(zos, "xl/worksheets/sheet2.xml", guideSheetXml)
            }
        }

        return outputFile
    }

    private fun writeZipEntry(zos: ZipOutputStream, entryName: String, content: String) {
        val entry = ZipEntry(entryName)
        zos.putNextEntry(entry)
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        zos.write(bytes, 0, bytes.size)
        zos.closeEntry()
    }

    private fun escapeXml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun buildContentTypesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

    private fun buildRootRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private fun buildWorkbookRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private fun buildWorkbookXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Import Ledger" sheetId="1" r:id="rId1"/>
    <sheet name="Guide &amp; Members" sheetId="2" r:id="rId2"/>
  </sheets>
</workbook>"""

    private fun buildStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="1">
    <numFmt numFmtId="164" formatCode="&quot;₹&quot;#,##0.00"/>
  </numFmts>
  <fonts count="5">
    <font><sz val="10"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF2E7D32"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFDC2626"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF182B49"/><name val="Calibri"/></font>
  </fonts>
  <fills count="4">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF182B49"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
  </cellStyleXfs>
  <cellXfs count="7">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">
      <alignment horizontal="center" vertical="center"/>
    </xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"/>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1">
      <alignment horizontal="center"/>
    </xf>
    <xf numFmtId="164" fontId="2" fillId="0" borderId="1" xfId="0" applyFont="1" applyNumberFormat="1" applyBorder="1" applyAlignment="1">
      <alignment horizontal="right"/>
    </xf>
    <xf numFmtId="164" fontId="3" fillId="0" borderId="1" xfId="0" applyFont="1" applyNumberFormat="1" applyBorder="1" applyAlignment="1">
      <alignment horizontal="right"/>
    </xf>
    <xf numFmtId="0" fontId="4" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
  </cellXfs>
</styleSheet>"""

    private fun buildImportSheetXml(todayStr: String, samplePayer: String): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<cols>""")
        sb.append("""<col min="1" max="1" width="15" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="13" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="26" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="14" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="20" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="28" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="28" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="16" customWidth="1"/>""")
        sb.append("""<col min="9" max="9" width="16" customWidth="1"/>""")
        sb.append("""</cols>""")
        sb.append("""<sheetData>""")

        // Row 1: Exact headers
        sb.append("""<row r="1" ht="24" customHeight="1">""")
        sb.append("""<c r="A1" s="1" t="inlineStr"><is><t>Date</t></is></c>""")
        sb.append("""<c r="B1" s="1" t="inlineStr"><is><t>Type</t></is></c>""")
        sb.append("""<c r="C1" s="1" t="inlineStr"><is><t>Party / Description</t></is></c>""")
        sb.append("""<c r="D1" s="1" t="inlineStr"><is><t>Mode</t></is></c>""")
        sb.append("""<c r="E1" s="1" t="inlineStr"><is><t>Paid By</t></is></c>""")
        sb.append("""<c r="F1" s="1" t="inlineStr"><is><t>Notes / Memo</t></is></c>""")
        sb.append("""<c r="G1" s="1" t="inlineStr"><is><t>Tags</t></is></c>""")
        sb.append("""<c r="H1" s="1" t="inlineStr"><is><t>Received (₹)</t></is></c>""")
        sb.append("""<c r="I1" s="1" t="inlineStr"><is><t>Paid (₹)</t></is></c>""")
        sb.append("""</row>""")

        val safePayer = escapeXml(samplePayer)

        // Row 2: Sample YOU GAVE row
        sb.append("""<row r="2">""")
        sb.append("""<c r="A2" s="3" t="inlineStr"><is><t>$todayStr</t></is></c>""")
        sb.append("""<c r="B2" s="5" t="inlineStr"><is><t>YOU GAVE</t></is></c>""")
        sb.append("""<c r="C2" s="2" t="inlineStr"><is><t>Labour Suresh</t></is></c>""")
        sb.append("""<c r="D2" s="3" t="inlineStr"><is><t>UPI</t></is></c>""")
        sb.append("""<c r="E2" s="2" t="inlineStr"><is><t>$safePayer</t></is></c>""")
        sb.append("""<c r="F2" s="2" t="inlineStr"><is><t>Sample expense row (edit or replace)</t></is></c>""")
        sb.append("""<c r="G2" s="2" t="inlineStr"><is><t>#labour</t></is></c>""")
        sb.append("""<c r="H2" s="2"/>""")
        sb.append("""<c r="I2" s="5"><v>1000.0</v></c>""")
        sb.append("""</row>""")

        // Row 3: Sample YOU GOT row
        sb.append("""<row r="3">""")
        sb.append("""<c r="A3" s="3" t="inlineStr"><is><t>$todayStr</t></is></c>""")
        sb.append("""<c r="B3" s="4" t="inlineStr"><is><t>YOU GOT</t></is></c>""")
        sb.append("""<c r="C3" s="2" t="inlineStr"><is><t>Client Advance</t></is></c>""")
        sb.append("""<c r="D3" s="3" t="inlineStr"><is><t>Netbanking</t></is></c>""")
        sb.append("""<c r="E3" s="2" t="inlineStr"><is><t>$safePayer</t></is></c>""")
        sb.append("""<c r="F3" s="2" t="inlineStr"><is><t>Sample income row (edit or replace)</t></is></c>""")
        sb.append("""<c r="G3" s="2" t="inlineStr"><is><t>#advance</t></is></c>""")
        sb.append("""<c r="H3" s="4"><v>5000.0</v></c>""")
        sb.append("""<c r="I3" s="2"/>""")
        sb.append("""</row>""")

        // Row 4: Sample YOU GAVE row with empty Notes / Memo and multiple comma-separated tags
        sb.append("""<row r="4">""")
        sb.append("""<c r="A4" s="3" t="inlineStr"><is><t>$todayStr</t></is></c>""")
        sb.append("""<c r="B4" s="5" t="inlineStr"><is><t>YOU GAVE</t></is></c>""")
        sb.append("""<c r="C4" s="2" t="inlineStr"><is><t>Cement &amp; Sand Supplier</t></is></c>""")
        sb.append("""<c r="D4" s="3" t="inlineStr"><is><t>Cash</t></is></c>""")
        sb.append("""<c r="E4" s="2" t="inlineStr"><is><t>$safePayer</t></is></c>""")
        sb.append("""<c r="F4" s="2"/>""")
        sb.append("""<c r="G4" s="2" t="inlineStr"><is><t>#materials, #cement, #urgent</t></is></c>""")
        sb.append("""<c r="H4" s="2"/>""")
        sb.append("""<c r="I4" s="5"><v>2500.0</v></c>""")
        sb.append("""</row>""")

        sb.append("""</sheetData>""")
        sb.append("""</worksheet>""")
        return sb.toString()
    }

    private fun buildGuideSheetXml(
        projectName: String,
        validMemberNames: List<String>,
        todayStr: String
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<cols>""")
        sb.append("""<col min="1" max="1" width="26" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="64" customWidth="1"/>""")
        sb.append("""</cols>""")
        sb.append("""<sheetData>""")

        val guideRows = listOf(
            "IMPORT GUIDE — ${projectName.uppercase(Locale.ENGLISH)}" to "",
            "Date" to "Use format like '$todayStr' (dd MMM yyyy) or standard Excel Date cells. Also accepts dd/MM/yyyy, dd-MM-yyyy, and yyyy-MM-dd.",
            "Type" to "Must be 'YOU GAVE' (expense) or 'YOU GOT' (received/income).",
            "Party / Description" to "Required name or description of the party/supplier.",
            "Mode" to "Optional (blank defaults to UPI). Allowed: UPI, Cash, Cheque, Netbanking.",
            "Paid By" to "Must exactly match a current project member name (case-insensitive): ${validMemberNames.joinToString(", ").ifBlank { "No members" }}.",
            "Notes / Memo" to "Optional notes for the transaction (can be left empty).",
            "Tags" to "Optional — leave blank or add one or multiple comma-separated tags (e.g., #materials, #cement, #urgent). New tags are auto-created in the project.",
            "Received (₹)" to "Required positive amount for YOU GOT rows; leave blank for YOU GAVE rows.",
            "Paid (₹)" to "Required positive amount for YOU GAVE rows; leave blank for YOU GOT rows.",
            "Exported Files" to "You can also edit and re-import .xlsx reports exported directly from SpendSync."
        )

        guideRows.forEachIndexed { idx, (label, desc) ->
            val r = idx + 1
            val styleA = if (idx == 0) "6" else "1"
            val styleB = if (idx == 0) "6" else "2"
            sb.append("""<row r="$r">""")
            sb.append("""<c r="A$r" s="$styleA" t="inlineStr"><is><t>${escapeXml(label)}</t></is></c>""")
            sb.append("""<c r="B$r" s="$styleB" t="inlineStr"><is><t>${escapeXml(desc)}</t></is></c>""")
            sb.append("""</row>""")
        }

        sb.append("""</sheetData>""")
        sb.append("""</worksheet>""")
        return sb.toString()
    }
}
