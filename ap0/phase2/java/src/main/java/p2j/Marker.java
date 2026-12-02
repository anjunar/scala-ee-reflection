package p2j;

import java.lang.annotation.*;

/** A Java annotation interface: not described, not modelled (ADR-022). */
@Retention(RetentionPolicy.RUNTIME)
public @interface Marker { String value() default "m"; }
