package e;

import lombok.*;

@Data @AllArgsConstructor
public class Lom { private int a; private String b; }

@Value @Builder @With
class Lom2 { int c; int hand(int k) { return k > 0 && c > 0 ? k : c; } }
