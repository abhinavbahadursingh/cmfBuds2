package dev.buddeck.bridge

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import dev.buddeck.bridge.spec.NativeBudDeckSpec

/** Registers [BudDeckModule] as a TurboModule. */
class BudDeckPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeBudDeckSpec.NAME) BudDeckModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(
            NativeBudDeckSpec.NAME to ReactModuleInfo(
                name = NativeBudDeckSpec.NAME,
                className = NativeBudDeckSpec.NAME,
                canOverrideExistingModule = false,
                needsEagerInit = false,
                isCxxModule = false,
                isTurboModule = true,
            ),
        )
    }
}
