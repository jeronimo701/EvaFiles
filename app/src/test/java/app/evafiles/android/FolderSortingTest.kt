package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class FolderSortingTest {
    private val root=folderSortKey("local","/storage/emulated/0")
    private val down=folderSortKey("local","/storage/emulated/0/Download")
    
    @Test fun downloadsNewestDoesNotChangeTheRoot() {
        val rules=SortRules().current(down,FolderOrder.NEWEST)
        assertEquals(FolderOrder.NEWEST,rules.order(down))
        assertEquals(FolderOrder.NAME_ASC,rules.order(root))
        assertEquals(FolderOrder.NAME_ASC,rules.order(null))
        assertTrue(rules.current(down,FolderOrder.NAME_ASC).overrides.isEmpty())
    }

    @Test fun explicitAllUpdatesFoldersAndFutureDefaults() {
        val rules=SortRules().current(down,FolderOrder.OLDEST).all(FolderOrder.NEWEST)
        assertEquals(FolderOrder.NEWEST,rules.order(down))
        assertEquals(FolderOrder.NEWEST,rules.order(root))
        assertTrue(rules.overrides.isEmpty())
        assertEquals(FolderOrder.NAME_ASC,rules.current(root,FolderOrder.NAME_ASC).order(root))
    }

    @Test fun folderKeysSeparateProvidersAndSegmentsWithoutStoringInputs() {
        assertEquals(down,folderSortKey("local","/storage/emulated/0/Download"))
        assertTrue(down.matches(Regex("f_[0-9a-f]{64}")))
        assertNotEquals(root,down)
        assertNotEquals(folderSortKey("net","a","b/c"),folderSortKey("net","a/b","c"))
        assertNotEquals(folderSortKey("saf","provider-A","item"),folderSortKey("saf","provider-B","item"))
    }

    @Test fun newestAndOldestPutMissingOrInvalidDatesLast() {
        val rows=listOf(
            PaneFile("d","Афиша",true,modifiedAt=500),
            PaneFile("a","Схема",false,modifiedAt=2000),
            PaneFile("b","Ярлык",false,modifiedAt=null),
            PaneFile("c","Архив",false,modifiedAt=0),
            PaneFile("e","Схема",false,modifiedAt=2000)
        )
        assertEquals(listOf("a","e","d","c","b"),sortedFolderRows(rows,FolderOrder.NEWEST).map{it.id})
        assertEquals(listOf("d","a","e","c","b"),sortedFolderRows(rows,FolderOrder.OLDEST).map{it.id})
        assertEquals("Дата неизвестна",modificationLabel(null))
    }

    @Test fun nameOrderIsCyrillicWithDirectoriesFirstBothWays() {
        val rows=listOf(
            PaneFile("1","Ящик",true),
            PaneFile("2","Архив",false),
            PaneFile("3","Смета",false),
            PaneFile("4","Бумаги",true)
        )
        assertEquals(listOf("4","1","2","3"),sortedFolderRows(rows,FolderOrder.NAME_ASC).map{it.id})
        assertEquals(listOf("1","4","3","2"),sortedFolderRows(rows,FolderOrder.NAME_DESC).map{it.id})
    }
}
