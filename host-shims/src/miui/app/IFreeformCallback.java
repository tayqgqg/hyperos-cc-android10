package miui.app;

/** Load-time placeholder (absent on MIUI 12.0.3). Real AIDL has callback methods; subclasses may override them freely. */
public interface IFreeformCallback extends android.os.IInterface {
    abstract class Stub extends android.os.Binder implements IFreeformCallback {
        public Stub() {}
        @Override public android.os.IBinder asBinder() { return this; }
    }
}
