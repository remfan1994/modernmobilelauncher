package android.app;
public final class Person implements android.os.Parcelable {
    private final CharSequence name;
    private Person(CharSequence name) { this.name=name; }
    public CharSequence getName() { return name; }
    public static final class Builder {
        private CharSequence name;
        public Builder setName(CharSequence name) { this.name=name; return this; }
        public Person build() { return new Person(name); }
    }
}
