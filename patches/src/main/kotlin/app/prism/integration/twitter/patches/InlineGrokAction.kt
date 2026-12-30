package app.prism.integration.twitter.patches

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.InstructionLocation.MatchBeforeWithin
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val POST = "Lcom/x/urt/items/post/"
private const val GROK = "${POST}grok/"
private const val CONTEXT = "Landroid/content/Context;"
private const val LIST = "Ljava/util/List;"
private const val STRING = "Ljava/lang/String;"
private const val TAP = "Lkotlin/jvm/functions/Function0;"
private const val MENU = "Lkotlin/jvm/functions/Function1;"
private const val COMPOSABLE = "Landroidx/compose/runtime/internal/"
private const val PRISM_ACTION = "Lapp/prism/integration/twitter/PrismInlineAction;"

internal fun replaceInlineGrokAction(unit: FieldReference, labelId: Int, stringLookup: MethodReference) {
    val inlineFlag = findInlinePlacementFlag()
    val wrapper = Fingerprint(
        definingClass = POST,
        isStatic = true,
        returnType = "V",
        parameters = listOf(inlineFlag.definingClass, GROK, MODIFIER, COMPOSABLE, COMPOSER, "I", "I"),
        filters = listOf(
            fieldAccess(
                definingClass = "Landroidx/compose/ui/platform/AndroidCompositionLocals_androidKt;",
                opcode = Opcode.SGET_OBJECT,
            ),
            checkCast(CONTEXT, MatchAfterWithin(4)),
            fieldAccess(
                definingClass = inlineFlag.definingClass,
                type = LIST,
                opcode = Opcode.IGET_OBJECT,
                location = MatchAfterImmediately(),
            ),
            methodCall(
                definingClass = POST,
                name = "<init>",
                parameters = listOf(inlineFlag.definingClass, "B"),
                opcode = Opcode.INVOKE_DIRECT,
                location = MatchAfterWithin(18),
            ),
            checkCast(TAP, MatchAfterWithin(3)),
            methodCall(
                definingClass = GROK,
                returnType = "V",
                parameters = listOf(
                    GROK, LIST, "Z", TAP, MENU, "Landroidx/compose/material3/", MODIFIER,
                    COMPOSABLE, COMPOSER, "I", "I",
                ),
                opcode = Opcode.INVOKE_STATIC_RANGE,
            ),
            opcode(Opcode.MOVE_OBJECT, MatchBeforeWithin(2)),
        ),
    ).matchAllOrNull()?.singleOrNull()
        ?: throw PatchException("Expected one NewX post renderer that binds the Grok action to its post")

    val matches = wrapper.instructionMatches
    val context = matches[1].getInstruction<OneRegisterInstruction>().registerA
    val menu = matches[2].getInstruction<TwoRegisterInstruction>()
    val post = menu.registerB
    val originalTap = matches[3].getInstruction<FiveRegisterInstruction>()
    val tap = matches[4].getInstruction<OneRegisterInstruction>().registerA
    val sharedCall = matches[5]
    val tapMove = matches[6].getInstruction<TwoRegisterInstruction>()
    val sharedArguments = sharedCall.getInstruction<RegisterRangeInstruction>().startRegister
    if (originalTap.registerC != tap || originalTap.registerD != post ||
        tapMove.registerA != sharedArguments + 3 || tapMove.registerB != tap || menu.registerA != sharedArguments + 1
    ) {
        throw PatchException("NewX Grok callback or menu does not flow into the expected action parameters")
    }

    // Use the same AvailablePost instance that the native click callback captured.
    val insertion = matches[4].index + 1
    wrapper.method.addInstructions(
        insertion,
        """
            iget-boolean t0, v$post, $inlineFlag
            if-eqz t0, :stock_action
            sget-object t0, $unit
            invoke-static {v$context, v$post, t0}, $PRISM_ACTION->create($CONTEXT$OBJECT$OBJECT)$TAP
            move-result-object v$tap
            invoke-static {}, Ljava/util/Collections;->emptyList()Ljava/util/List;
            move-result-object v${menu.registerA}
        """,
        ExternalLabel("stock_action", insertion),
    )

    adaptSharedGrokButton(sharedCall.methodReference, stringLookup, labelId)
}

private fun findInlinePlacementFlag(): FieldReference {
    val post = Fingerprint(
        definingClass = POST,
        name = "toString",
        parameters = emptyList(),
        returnType = STRING,
        filters = listOf(
            string("AvailablePost(entryId="),
            string(", showsAskGrokInActionBar="),
            string(", usesLightweightPostRegionTracker=", MatchAfterImmediately()),
            fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
            fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
            methodCall(
                parameters = listOf("Ljava/lang/StringBuilder;", "Z", STRING, "Z", STRING),
                returnType = "V",
                opcode = Opcode.INVOKE_STATIC,
                location = MatchAfterImmediately(),
            ),
        ),
    ).matchAllOrNull()?.singleOrNull()
        ?: throw PatchException("Could not identify the NewX AvailablePost inline Grok placement flag")

    val matches = post.instructionMatches
    val append = matches[5].getInstruction<FiveRegisterInstruction>()
    val flag = matches[4]
    if (flag.fieldReference.definingClass != post.originalMethod.definingClass ||
        append.registerE != matches[1].getInstruction<OneRegisterInstruction>().registerA ||
        append.registerF != flag.getInstruction<TwoRegisterInstruction>().registerA
    ) {
        throw PatchException("NewX AvailablePost does not describe the matched field as its inline Grok placement flag")
    }
    return flag.fieldReference
}

private fun adaptSharedGrokButton(button: MethodReference, stringLookup: MethodReference, labelId: Int) {
    val nativeMenuLabel = resourceId(ResourceType.STRING, "ask_grok_menu_action")
    val renderer = Fingerprint(
        definingClass = button.definingClass,
        name = button.name,
        parameters = button.parameterTypes.map(CharSequence::toString),
        returnType = "V",
        filters = listOf(
            methodCall(
                definingClass = "Landroidx/compose/ui/input/pointer/",
                returnType = MODIFIER,
                parameters = listOf(
                    MODIFIER, OBJECT, OBJECT, "Landroidx/compose/ui/input/pointer/PointerInputEventHandler;",
                ),
                opcode = Opcode.INVOKE_STATIC,
            ),
            opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
            literal(nativeMenuLabel, location = MatchAfterWithin(5)),
            methodCall(stringLookup, MatchAfterImmediately()),
            methodCall(
                definingClass = "Landroidx/compose/foundation/",
                returnType = MODIFIER,
                parameters = listOf(
                    MODIFIER, "Landroidx/compose/foundation/interaction/", "Landroidx/compose/foundation/",
                    "Z", STRING, "Landroidx/compose/ui/semantics/", STRING, TAP, TAP, "Z", TAP, "I",
                ),
                opcode = Opcode.INVOKE_STATIC_RANGE,
                location = MatchAfterWithin(16),
            ),
        ),
    ).matchAllOrNull()?.singleOrNull()
        ?: throw PatchException("Expected one NewX Grok button with a native pointer handler and combined click action")

    val (pointer, pointerResult, _, lookup, click) = renderer.instructionMatches
    val modifier = pointer.getInstruction<FiveRegisterInstruction>().registerC
    val decorated = pointerResult.getInstruction<OneRegisterInstruction>().registerA
    val composer = lookup.getInstruction<FiveRegisterInstruction>().registerC
    val clickLabel = click.getInstruction<RegisterRangeInstruction>().startRegister + 4
    val method = renderer.method
    method.addInstructions(
        click.index,
        """
            move-object/from16 t0, p3
            instance-of t0, t0, $PRISM_ACTION
            if-eqz t0, :native_click
            const v$clickLabel, $labelId
            invoke-static {v$composer, v$clickLabel}, $stringLookup
            move-result-object v$clickLabel
        """,
        ExternalLabel("native_click", click),
    )

    // Grok's pointer modifier dispatches menu gestures separately from Compose's combined click.
    method.addInstructions(
        pointer.index,
        """
            move-object/from16 t0, p3
            instance-of t0, t0, $PRISM_ACTION
            if-eqz t0, :native_pointer
            move-object v$decorated, v$modifier
            goto :after_pointer
        """,
        ExternalLabel("native_pointer", pointer),
        ExternalLabel("after_pointer", pointerResult.index + 1),
    )
}
