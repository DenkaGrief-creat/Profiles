package pizza.cherry.prof;

public final class RankLadder {
   private static final RankLadder.Step[] STEPS = new RankLadder.Step[]{
      step("bronze_3", 0L, 166L),
      step("bronze_2", 167L, 333L),
      step("bronze_1", 334L, 499L),
      step("silver_3", 500L, 599L),
      step("silver_2", 600L, 699L),
      step("silver_1", 700L, 799L),
      step("gold_3", 800L, 933L),
      step("gold_2", 934L, 1066L),
      step("gold_1", 1067L, 1199L),
      step("platina_3", 1200L, 1299L),
      step("platina_2", 1300L, 1399L),
      step("platina_1", 1400L, 1499L),
      step("crimson_3", 1500L, 1599L),
      step("crimson_2", 1600L, 1699L),
      step("crimson_1", 1700L, 1799L),
      step("iridescent", 1800L, null)
   };

   private RankLadder() {
   }

   public static RankLadder.Progress progress(String rank, Long points) {
      if (points == null) {
         return null;
      } else {
         int index = rank != null ? indexOf(RankIcons.iconName(rank)) : -1;
         if (index < 0) {
            index = indexForPoints(points);
         }

         if (index >= 0 && index < STEPS.length - 1) {
            long from = STEPS[index].from();
            long to = STEPS[index + 1].from();
            if (to <= from) {
               return null;
            } else {
               float fraction = (float)((double)(points - from) / (double)(to - from));
               fraction = Math.max(0.0F, Math.min(1.0F, fraction));
               return new RankLadder.Progress(to, Math.max(0L, to - points), fraction);
            }
         } else {
            return null;
         }
      }
   }

   public static RankLadder.Position around(String rank, Long points) {
      int index = -1;
      String displayIcon = null;
      if (rank != null) {
         String icon = RankIcons.iconName(rank);
         index = indexOf(icon);
         if (index >= 0) {
            displayIcon = icon;
         } else if (!RankIcons.NO_RANK.equals(icon)) {
            displayIcon = icon;
         }
      }

      if (index < 0 && points != null) {
         index = indexForPoints(points);
      }

      if (index < 0) {
         return null;
      } else {
         RankLadder.Step current = STEPS[index];
         if (displayIcon == null) {
            displayIcon = current.icon();
         }

         RankLadder.Step lower = index > 0 ? STEPS[index - 1] : null;
         RankLadder.Step higher = index < STEPS.length - 1 ? STEPS[index + 1] : null;
         long rangeFrom = lower != null ? lower.from() : current.from();
         long rangeTo = higher != null ? higher.from() : current.from();
         float fraction;
         if (rangeTo > rangeFrom && points != null) {
            fraction = (float)((double)(points - rangeFrom) / (double)(rangeTo - rangeFrom));
            fraction = Math.max(0.0F, Math.min(1.0F, fraction));
         } else if (rangeTo > rangeFrom) {
            fraction = (float)((double)(current.from() - rangeFrom) / (double)(rangeTo - rangeFrom));
            fraction = Math.max(0.0F, Math.min(1.0F, fraction));
         } else {
            fraction = higher == null ? 1.0F : 0.0F;
         }

         return new RankLadder.Position(displayIcon, current, lower, higher, fraction);
      }
   }

   private static int indexOf(String icon) {
      for (int i = 0; i < STEPS.length; i++) {
         if (STEPS[i].icon().equals(icon)) {
            return i;
         }
      }

      return -1;
   }

   private static int indexForPoints(long points) {
      for (int i = STEPS.length - 1; i >= 0; i--) {
         if (points >= STEPS[i].from()) {
            return i;
         }
      }

      return 0;
   }

   private static RankLadder.Step step(String icon, long from, Long to) {
      int separator = icon.lastIndexOf(95);
      String family = icon;
      String tier = null;
      if (separator > 0) {
         family = icon.substring(0, separator);
         String suffix = icon.substring(separator + 1);
         switch (suffix) {
            case "1":
               tier = "I";
               break;
            case "2":
               tier = "II";
               break;
            case "3":
               tier = "III";
               break;
            default:
               family = icon;
         }
      }

      return new RankLadder.Step(icon, family, tier, from, to);
   }

   public record Progress(long nextPoints, long leftPoints, float fraction) {
   }

   public record Position(String icon, RankLadder.Step current, RankLadder.Step lower, RankLadder.Step higher, float fraction) {
   }

   public record Step(String icon, String family, String tier, long from, Long to) {
   }
}
