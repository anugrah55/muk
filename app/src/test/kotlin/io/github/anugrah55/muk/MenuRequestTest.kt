package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class MenuRequestTest {
    private val order = "Open Zomato and order chicken boneless biryani from Example Kitchen"
    private fun item(id: Int, key: String, label: String, tap: Boolean=false,
                     bounds: Box = Box(20,100,280,150)) =
        Element(id,"View",label,MenuRequest.APP+":id/"+key,bounds,tap,owner=MenuRequest.APP)
    private fun menu(name: String = "Boneless Chicken Biryani") = Screen(MenuRequest.APP,"",listOf(
        item(1,"title","Example Kitchen"),
        item(2,"base_container","$name ₹220 ADD",true,Box(0,80,1000,320)),
        item(3,"dish_name",name),
        item(4,"dish_final_price","₹220"),
        item(5,"text_view_title","ADD",true,Box(500,100,580,150))
    ),1080,2340)

    @Test fun orderVariantsRemainOneTask() {
        for (sentence in listOf(order,"Order chicken boneless biryani from Example Kitchen on Zomato",
                "Open Zomato then order chicken boneless biryani from Example Kitchen")) {
            val request = MenuRequest.parse(sentence)!!
            assertEquals("Example Kitchen",request.restaurant)
            assertTrue(request.ordering)
            assertEquals(Act("tap","id" to 5),request.decision(menu()))
        }
        assertNull(MenuRequest.parse("Order pasta from Example Kitchen"))
        assertNull(MenuRequest.parse("Open Zomato and order pasta from Example Kitchen then pay"))
    }

    @Test fun multiplePortionsNeverResolveByGuesswork() {
        val a = menu("Bowl Special Boneless Chicken Biryani")
        val b = menu("Special Boneless Chicken Biryani")
        val both = a.copy(elements=a.elements + b.elements[2].copy(id=6))
        val request = MenuRequest.parse(order)!!
        assertEquals("ask_user",request.decision(both)?.tool)
        assertEquals("ask_user",request.decision(b)?.tool)
        assertNull(request.decision(menu("Chicken Biryani")))
        assertNull(request.decision(a.copy(app="another.app")))
        assertNull(request.decision(a.copy(elements=a.elements.drop(1))))
    }

    @Test fun addRequiresExactRestaurantDishPriceAndHumanConfirmation() {
        val action = Act("tap","id" to 5)
        val s = menu()
        val review = Guard.evaluate(action,s,Mode.ACT,order)
        assertEquals(Verdict.CONFIRM,review.verdict)
        for (part in listOf("Example Kitchen","Boneless Chicken Biryani","₹220")) assertTrue(part in review.reason)
        for (bad in listOf(s.copy(elements=s.elements.filterNot { it.id==4 }),
                s.copy(elements=s.elements.map { if (it.id == 5) it.copy(bounds=Box(500,700,550,751)) else it }),
                menu("Boneless Chicken Biryani Family Pack"))) {
            assertEquals(Verdict.HANDOFF,Guard.evaluate(action,bad,Mode.ACT,order).verdict)
        }
        assertEquals(Verdict.HANDOFF,Guard.evaluate(action,s,Mode.ACT,"check the menu").verdict)
    }

    @Test fun existingCartAndReplaceControlsStayUntouched() {
        for (label in listOf("View Cart","Replace cart","Reorder","Confirm order","Pay","Checkout","Place order")) {
            val screen = menu().copy(elements=listOf(item(1,"action",label,true)))
            assertEquals(Verdict.HANDOFF,Guard.evaluate(Act("tap","id" to 1),screen,Mode.ACT,order).verdict)
        }
        assertTrue(Guard.privatePackage(MenuRequest.APP))
    }

    @Test fun popupPricesComeOnlyFromTheActiveResultCard() {
        val s = menu()
        val search = s.copy(elements=listOf(
            item(1,"backButtonSearch","Back",true),
            item(2,"edittext","Rice · Search in Example Kitchen").copy(editable=true,focused=true),
            item(3,"","In Sides Rice ₹129 ADD",true,Box(0,80,1000,320)).copy(role="FrameLayout",viewId=""),
            item(4,"dish_name","Rice"),
            item(5,"dish_final_price","₹129"),
            item(6,"text_view_title","ADD",true,Box(500,100,580,150)),
            item(7,"title","Example Kitchen"),
            item(8,"dish_final_price","₹999"),
            item(9,"text_view_title","ADD",true)
        ))
        val request = MenuRequest("Example Kitchen","Rice",true)
        assertFalse(request.searchEmpty(request.menuField(search)!!))
        val item = request.matches(search).single()
        assertEquals("₹129",item.price)
        assertEquals(6,item.add?.id)
        assertTrue(request.matches(search.copy(elements=search.elements.filter { it.id != 4 })).isEmpty())
    }

    @Test fun spokenOptionsExpireAndCantSupplyApprovalOrCommands() {
        val choice = MenuRequest.Choice("Example Kitchen",listOf("Bowl Rice","Special Rice","Rice then pay"),1000)
        assertEquals("Order Special Rice from Example Kitchen on Zomato",
            choice.resolve("The second one.",MenuRequest.APP,3200))
        for (text in listOf("yes","approve","cancel","third","fourth","second then pay"))
            assertNull(choice.resolve(text,MenuRequest.APP,3200))
        assertNull(choice.resolve("first","another.app",3200))
        assertNull(choice.resolve("first",MenuRequest.APP,48000))
        val control = menu().elements[4]
        val selection = choice.resolve("first",MenuRequest.APP,2200)!!
        assertEquals(Verdict.CONFIRM,Guard.evaluate(Act("tap","id" to control.id),
            menu("Bowl Rice"),Mode.ACT,selection).verdict)
    }

    @Test fun onlyExactRestaurantCardsQualify() {
        val home = menu().copy(elements=listOf(
            item(1,"","Example Kitchen 4.2",true),item(2,"","Example Kitchen"),
            item(3,"","Example Kitchen All outlets",true),item(4,"","View Cart",true)))
        val request = MenuRequest.parse(order)!!
        assertEquals(1,request.merchantRows(home).single().id)
        assertEquals(listOf(order),TaskSequence.split(order))
    }
}
